package com.harf29.commerce.orderhistory;

import com.harf29.commerce.orderhistory.OrderHistoryRepository.OrderSummaryRow;
import com.harf29.commerce.orderhistory.OrderHistoryRepository.ShipmentRow;
import com.harf29.commerce.checkout.CheckoutDraftRepository;
import com.harf29.commerce.notification.NotificationService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class OrderHistoryService {
    private final OrderHistoryRepository repository;
    private final OrderHistoryProperties properties;
    private final ObjectMapper json;
    private final CheckoutDraftRepository drafts;
    private final NotificationService notifications;
    private final com.harf29.commerce.invoicing.InvoicePreparationService invoices;
    private final com.harf29.commerce.invoicing.InvoiceCreditService creditDocuments;
    private final com.harf29.commerce.pricing.PricingService pricing;
    private final com.harf29.commerce.orderexport.OrderExportService orderExports;
    private final com.harf29.commerce.carrier.CarrierTrackingService carrierTracking;

    public OrderHistoryService(
        OrderHistoryRepository repository,
        OrderHistoryProperties properties,
        ObjectMapper json,
        CheckoutDraftRepository drafts,
        NotificationService notifications,
        com.harf29.commerce.invoicing.InvoicePreparationService invoices,
        com.harf29.commerce.invoicing.InvoiceCreditService creditDocuments,
        com.harf29.commerce.pricing.PricingService pricing,
        com.harf29.commerce.orderexport.OrderExportService orderExports,
        com.harf29.commerce.carrier.CarrierTrackingService carrierTracking
    ) {
        this.carrierTracking = carrierTracking;
        this.orderExports = orderExports;
        this.repository = repository;
        this.properties = properties;
        this.json = json;
        this.drafts = drafts;
        this.notifications = notifications;
        this.invoices = invoices;
        this.creditDocuments = creditDocuments;
        this.pricing = pricing;
    }

    @Transactional(readOnly = true)
    public List<OrderSummary> list(long accountId) {
        return repository.list(accountId).stream()
            .map(this::summary)
            .toList();
    }

    @Transactional(readOnly = true)
    public OrderDetail get(long accountId, String orderKey) {
        OrderSummaryRow order = repository.findOwned(accountId, orderKey)
            .orElseThrow(() -> new OrderHistoryException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        return detail(order);
    }

    @Transactional
    public OrderDetail cancel(long accountId, String orderKey) {
        OrderSummaryRow order = repository.lockOwned(accountId, orderKey);

        if (repository.hasShippedPackage(order.id())) {
            throw new OrderHistoryException(
                HttpStatus.CONFLICT,
                "Sevk edilmiş sipariş iptal edilemez."
            );
        }
        if (!"AWAITING_PAYMENT".equals(order.status())) {
            throw new OrderHistoryException(
                HttpStatus.CONFLICT,
                "Yalnız ödeme bekleyen sipariş otomatik iptal edilebilir."
            );
        }

        repository.cancelUnpaid(order.id());
        pricing.releaseCoupon("order:" + order.orderKey());
        drafts.close(repository.checkoutDraftId(order.id()), OffsetDateTime.now(ZoneOffset.UTC));
        repository.addEvent(
            order.id(),
            "ORDER_CANCELLED",
            "CUSTOMER",
            "Sipariş müşteri tarafından iptal edildi.",
            "{}"
        );
        notifications.enqueueOrderEvent(
            order.id(),
            "ORDER_CANCELLED",
            "CANCELLED",
            java.util.Map.of()
        );

        OrderSummaryRow updated = repository.findOwned(accountId, orderKey).orElseThrow();
        return detail(updated);
    }

    @Transactional
    public OrderDetail upsertShipment(
        String operationsToken,
        String orderKey,
        ShipmentInput input
    ) {
        requireOperations(operationsToken);
        OrderSummaryRow order = repository.lockByKey(orderKey)
            .orElseThrow(() -> new OrderHistoryException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));

        if (!"PAID".equals(order.status())) {
            throw new OrderHistoryException(
                HttpStatus.CONFLICT,
                "Yalnız ödemesi tamamlanmış siparişe paket eklenebilir."
            );
        }

        ShipmentInput valid = validateShipment(input);
        ShipmentRow shipment = repository.upsertShipment(
            order.id(),
            valid.packageKey(),
            valid.carrierName(),
            valid.trackingNumber(),
            valid.trackingUrl(),
            valid.status()
        );
        repository.updateFulfilment(order.id());

        repository.addEvent(
            order.id(),
            "SHIPMENT_" + shipment.status(),
            "STAFF",
            shipmentMessage(shipment),
            json.writeValueAsString(java.util.Map.of(
                "packageKey", shipment.packageKey(),
                "carrierName", shipment.carrierName(),
                "trackingNumber", shipment.trackingNumber() == null ? "" : shipment.trackingNumber()
            ))
        );
        if (java.util.Set.of("PREPARING", "SHIPPED", "DELIVERED").contains(shipment.status())) {
            notifications.enqueueOrderEvent(
                order.id(),
                "SHIPMENT_" + shipment.status(),
                "SHIPMENT:" + shipment.packageKey() + ":" + shipment.status(),
                java.util.Map.of(
                    "packageKey", shipment.packageKey(),
                    "carrierName", shipment.carrierName(),
                    "trackingNumber", shipment.trackingNumber() == null ? "" : shipment.trackingNumber()
                )
            );
        }

        OrderSummaryRow updated = repository.findByKey(orderKey).orElseThrow();
        return detail(updated);
    }

    private OrderDetail detail(OrderSummaryRow order) {
        var lines = repository.lines(order.id());
        var events = repository.events(order.id());
        var shipments = repository.shipments(order.id());
        boolean cancellationAllowed =
            "AWAITING_PAYMENT".equals(order.status())
            && shipments.stream().noneMatch(shipment ->
                "SHIPPED".equals(shipment.status()) || "DELIVERED".equals(shipment.status())
            );

        return new OrderDetail(
            summary(order),
            lines,
            events,
            shipments,
            cancellationAllowed,
            invoices.customerStatus(order.id()),
            orderExports.customerNotice(order.id(), order.status()),
            carrierTracking.timeline(order.id()),
            creditDocuments.customerCredits(order.id())
        );
    }

    private OrderSummary summary(OrderSummaryRow order) {
        return new OrderSummary(
            order.orderKey(),
            order.status(),
            order.fulfilmentStatus(),
            order.currency(),
            order.grandTotal(),
            order.paidAt(),
            order.createdAt(),
            order.updatedAt()
        );
    }

    private ShipmentInput validateShipment(ShipmentInput input) {
        if (input == null) {
            throw new OrderHistoryException(HttpStatus.BAD_REQUEST, "Paket bilgisi zorunludur.");
        }
        String packageKey = clean(input.packageKey(), 64, "Paket anahtarı");
        String carrierName = clean(input.carrierName(), 120, "Taşıyıcı adı");
        String status = input.status() == null ? "" : input.status().trim().toUpperCase();
        if (!List.of("PREPARING", "SHIPPED", "DELIVERED", "CANCELLED").contains(status)) {
            throw new OrderHistoryException(HttpStatus.BAD_REQUEST, "Geçersiz paket durumu.");
        }

        String trackingNumber = optional(input.trackingNumber(), 180);
        String trackingUrl = optional(input.trackingUrl(), 500);
        if (trackingUrl != null) {
            try {
                URI uri = URI.create(trackingUrl);
                if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                    throw new IllegalArgumentException();
                }
            } catch (IllegalArgumentException invalid) {
                throw new OrderHistoryException(
                    HttpStatus.BAD_REQUEST,
                    "Takip bağlantısı yalnız doğrulanmış https URL olabilir."
                );
            }
        }

        if (("SHIPPED".equals(status) || "DELIVERED".equals(status))
            && trackingNumber == null) {
            throw new OrderHistoryException(
                HttpStatus.BAD_REQUEST,
                "Sevk edilmiş paket için takip numarası zorunludur."
            );
        }

        return new ShipmentInput(packageKey, carrierName, trackingNumber, trackingUrl, status);
    }

    private String shipmentMessage(ShipmentRow shipment) {
        return switch (shipment.status()) {
            case "PREPARING" -> "Paket hazırlanıyor.";
            case "SHIPPED" -> "Paket taşıyıcıya teslim edildi.";
            case "DELIVERED" -> "Paket teslim edildi.";
            case "CANCELLED" -> "Paket kaydı iptal edildi.";
            default -> "Paket durumu güncellendi.";
        };
    }

    private void requireOperations(String provided) {
        if (!properties.operationsEnabled()) {
            throw new OrderHistoryException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Personel sipariş operasyon API'si yapılandırılmadı."
            );
        }
        byte[] expected = properties.getOperationsToken().getBytes(StandardCharsets.UTF_8);
        byte[] actual = (provided == null ? "" : provided).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new OrderHistoryException(HttpStatus.UNAUTHORIZED, "Operasyon yetkisi geçersiz.");
        }
    }

    private String clean(String value, int max, String label) {
        String result = value == null ? "" : value.trim();
        if (result.isBlank() || result.length() > max) {
            throw new OrderHistoryException(HttpStatus.BAD_REQUEST, label + " geçersiz.");
        }
        return result;
    }

    private String optional(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String result = value.trim();
        if (result.length() > max) {
            throw new OrderHistoryException(HttpStatus.BAD_REQUEST, "Alan çok uzun.");
        }
        return result;
    }

    public record OrderSummary(
        String orderKey,
        String status,
        String fulfilmentStatus,
        String currency,
        java.math.BigDecimal grandTotal,
        java.time.OffsetDateTime paidAt,
        java.time.OffsetDateTime createdAt,
        java.time.OffsetDateTime updatedAt
    ) {}

    public record OrderDetail(
        OrderSummary order,
        List<OrderHistoryRepository.OrderLineRow> lines,
        List<OrderHistoryRepository.OrderEventRow> events,
        List<OrderHistoryRepository.ShipmentRow> shipments,
        boolean cancellationAllowed,
        com.harf29.commerce.invoicing.InvoicePreparationService.CustomerStatus invoice,
        com.harf29.commerce.orderexport.OrderExportService.CustomerNotice processing,
        List<com.harf29.commerce.carrier.CarrierTrackingService.TimelineEntry> tracking,
        List<com.harf29.commerce.invoicing.InvoiceCreditService.CustomerCredit> creditDocuments
    ) {}

    public record ShipmentInput(
        String packageKey,
        String carrierName,
        String trackingNumber,
        String trackingUrl,
        String status
    ) {}
}
