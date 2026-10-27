package com.harf29.commerce.order;

import com.harf29.commerce.account.CustomerAddress;
import com.harf29.commerce.account.CustomerAddressRepository;
import com.harf29.commerce.cart.CartRepository;
import com.harf29.commerce.cart.CartRepository.ItemRow;
import com.harf29.commerce.checkout.CheckoutDraftRepository;
import com.harf29.commerce.checkout.CheckoutDraftRepository.Draft;
import com.harf29.commerce.checkout.CheckoutService;
import com.harf29.commerce.checkout.CheckoutService.CheckoutView;
import com.harf29.commerce.order.OrderRepository.OrderLineRow;
import com.harf29.commerce.order.OrderRepository.OrderRow;
import com.harf29.commerce.order.PaymentAttemptRepository.PaymentAttempt;
import com.harf29.commerce.pricing.PricingService;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLine;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import com.harf29.commerce.notification.NotificationService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class OrderService {
    private final OrderRepository orders;
    private final InventoryReservationRepository reservations;
    private final PaymentAttemptRepository payments;
    private final CheckoutService checkout;
    private final CheckoutDraftRepository drafts;
    private final CustomerAddressRepository addresses;
    private final CartRepository carts;
    private final OrderProperties properties;
    private final ObjectMapper json;
    private final PricingService pricing;
    private final OrderHistoryRepository history;
    private final NotificationService notifications;
    private final com.harf29.commerce.invoicing.BillingProfileRepository billingProfiles;

    public OrderService(
        OrderRepository orders,
        InventoryReservationRepository reservations,
        PaymentAttemptRepository payments,
        CheckoutService checkout,
        CheckoutDraftRepository drafts,
        CustomerAddressRepository addresses,
        CartRepository carts,
        OrderProperties properties,
        ObjectMapper json,
        PricingService pricing,
        OrderHistoryRepository history,
        NotificationService notifications,
        com.harf29.commerce.invoicing.BillingProfileRepository billingProfiles
    ) {
        this.orders = orders;
        this.reservations = reservations;
        this.payments = payments;
        this.checkout = checkout;
        this.drafts = drafts;
        this.addresses = addresses;
        this.carts = carts;
        this.properties = properties;
        this.json = json;
        this.pricing = pricing;
        this.history = history;
        this.notifications = notifications;
        this.billingProfiles = billingProfiles;
    }

    @Transactional
    public PreparedOrder prepare(long accountId, String rawIdempotencyKey) {
        String idempotencyKey = validateIdempotency(rawIdempotencyKey);

        OrderRow existing = orders.findByIdempotency(accountId, idempotencyKey).orElse(null);
        if (existing != null) {
            return prepared(existing, true);
        }

        Draft draft = drafts.lock(accountId)
            .orElseThrow(() -> new OrderException(HttpStatus.CONFLICT, "Checkout taslağı bulunamadı."));

        existing = orders.findByIdempotency(accountId, idempotencyKey).orElse(null);
        if (existing != null) {
            return prepared(existing, true);
        }

        OrderRow active = orders.findActiveByCheckout(draft.id()).orElse(null);
        if (active != null) {
            throw new OrderException(
                HttpStatus.CONFLICT,
                "Bu checkout için zaten aktif bir sipariş hazırlandı."
            );
        }

        CheckoutView checkoutView = checkout.get(accountId);
        if (!checkoutView.readyForPayment() || checkoutView.quote() == null) {
            throw new OrderException(
                HttpStatus.CONFLICT,
                "Checkout fiyat, adres ve koşul doğrulaması tamamlanmadı."
            );
        }

        if (draft.shippingAddressId() == null
            || draft.billingAddressId() == null
            || draft.shippingMethod() == null
            || draft.termsVersion() == null
            || draft.termsAcceptedAt() == null
            || draft.quoteFingerprint() == null) {
            throw new OrderException(HttpStatus.CONFLICT, "Checkout snapshot eksik.");
        }

        CustomerAddress shipping = addresses.find(accountId, draft.shippingAddressId())
            .orElseThrow(() -> new OrderException(HttpStatus.CONFLICT, "Teslimat adresi bulunamadı."));
        CustomerAddress billing = addresses.find(accountId, draft.billingAddressId())
            .orElseThrow(() -> new OrderException(HttpStatus.CONFLICT, "Fatura adresi bulunamadı."));

        var cart = carts.getOrCreateCustomer(accountId);
        if (cart.id() != draft.cartId()) {
            throw new OrderException(HttpStatus.CONFLICT, "Checkout sepeti değişti.");
        }
        cart = carts.lock(cart.id());
        List<ItemRow> cartItems = carts.listItems(cart.id());
        if (cartItems.isEmpty()) {
            throw new OrderException(HttpStatus.CONFLICT, "Sepet boş.");
        }

        Quote quote = checkoutView.quote();
        Map<String, ItemRow> itemBySku = cartItems.stream()
            .collect(Collectors.toMap(ItemRow::skuCode, Function.identity()));

        for (QuoteLine line : quote.lines()) {
            if (!itemBySku.containsKey(line.skuCode())) {
                throw new OrderException(HttpStatus.CONFLICT, "Checkout satırları sepetle eşleşmiyor.");
            }
        }

        OffsetDateTime reservationExpiresAt = now().plusMinutes(
            Math.max(1, properties.getReservationTtlMinutes())
        );

        OrderRow order = orders.insert(
            "ord_" + UUID.randomUUID(),
            accountId,
            draft.id(),
            idempotencyKey,
            quote,
            draft.couponCode(),
            draft.shippingMethod(),
            json.writeValueAsString(shipping),
            json.writeValueAsString(billing),
            draft.termsVersion(),
            draft.termsAcceptedAt(),
            draft.quoteFingerprint(),
            reservationExpiresAt
        );

        billingProfiles.snapshotOrder(order.id(), draft.id());
        orders.insertPromotions(order.id(), quote.promotions());

        cartItems.stream()
            .sorted(Comparator.comparingLong(ItemRow::skuId))
            .forEach(item -> {
                QuoteLine line = quote.lines().stream()
                    .filter(candidate -> candidate.skuCode().equals(item.skuCode()))
                    .findFirst()
                    .orElseThrow(() -> new OrderException(
                        HttpStatus.CONFLICT,
                        "Sepet satırı fiyat teklifinde bulunamadı."
                    ));
                reservations.reserve(
                    order.id(),
                    item.skuId(),
                    line.quantity(),
                    reservationExpiresAt
                );
            });

        int lineNo = 1;
        for (QuoteLine line : quote.lines()) {
            ItemRow item = itemBySku.get(line.skuCode());
            orders.insertLine(order.id(), lineNo++, item.skuId(), line);
        }

        if (draft.couponCode() != null && !draft.couponCode().isBlank()) {
            pricing.consumeCoupon(draft.couponCode(), "order:" + order.orderKey());
        }

        payments.create(
            "pay_" + UUID.randomUUID(),
            order.id(),
            quote.grandTotal(),
            quote.currency()
        );
        history.addEvent(
            order.id(),
            "ORDER_CREATED",
            "SYSTEM",
            "Sipariş oluşturuldu, ödeme bekleniyor.",
            "{}"
        );
        notifications.enqueueOrderEvent(
            order.id(),
            "ORDER_CREATED",
            "CREATED",
            Map.of(
                "grandTotal", quote.grandTotal(),
                "currency", quote.currency()
            )
        );

        return prepared(order, false);
    }

    @Transactional(readOnly = true)
    public PreparedOrder get(long accountId, String orderKey) {
        OrderRow order = orders.findOwned(accountId, orderKey)
            .orElseThrow(() -> new OrderException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        return prepared(order, false);
    }

    private PreparedOrder prepared(OrderRow order, boolean idempotentReplay) {
        List<OrderLineRow> lines = orders.lines(order.id());
        PaymentAttempt attempt = payments.findByOrder(order.id()).orElse(null);
        return new PreparedOrder(
            order.orderKey(),
            order.status(),
            order.currency(),
            order.grandTotal(),
            order.shippingMethod(),
            order.reservationExpiresAt(),
            lines.stream().map(line -> new PreparedLine(
                line.skuCode(),
                line.productSlug(),
                line.productName(),
                line.quantity(),
                line.unitGross(),
                line.gross()
            )).toList(),
            attempt == null ? null : attempt.attemptKey(),
            attempt == null ? null : attempt.status(),
            idempotentReplay
        );
    }

    private String validateIdempotency(String value) {
        if (value == null) {
            throw new OrderException(HttpStatus.BAD_REQUEST, "Idempotency-Key zorunludur.");
        }
        String normalized = value.trim();
        if (normalized.length() < 8 || normalized.length() > 160
            || !normalized.matches("[A-Za-z0-9._:-]+")) {
            throw new OrderException(HttpStatus.BAD_REQUEST, "Geçersiz Idempotency-Key.");
        }
        return normalized;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    public record PreparedLine(
        String skuCode,
        String productSlug,
        String productName,
        java.math.BigDecimal quantity,
        java.math.BigDecimal unitGross,
        java.math.BigDecimal gross
    ) {}

    public record PreparedOrder(
        String orderKey,
        String status,
        String currency,
        java.math.BigDecimal grandTotal,
        String shippingMethod,
        OffsetDateTime reservationExpiresAt,
        List<PreparedLine> lines,
        String paymentAttemptKey,
        String paymentStatus,
        boolean idempotentReplay
    ) {}
}
