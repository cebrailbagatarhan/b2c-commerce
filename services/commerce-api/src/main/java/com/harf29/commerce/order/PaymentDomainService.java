package com.harf29.commerce.order;

import com.harf29.commerce.order.PaymentAttemptRepository.PaymentAttempt;
import com.harf29.commerce.orderhistory.OrderHistoryRepository;
import com.harf29.commerce.checkout.CheckoutDraftRepository;
import com.harf29.commerce.cart.CartRepository;
import com.harf29.commerce.notification.NotificationService;
import java.util.Map;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentDomainService {
    public static final String LATE_PAYMENT_REASON = "LATE_PAYMENT_AFTER_RESERVATION_EXPIRY";

    private final PaymentAttemptRepository payments;
    private final OrderRepository orders;
    private final InventoryReservationRepository reservations;
    private final ReconciliationRepository reconciliation;
    private final OrderHistoryRepository history;
    private final CheckoutDraftRepository drafts;
    private final CartRepository carts;
    private final NotificationService notifications;
    private final com.harf29.commerce.invoicing.InvoicePreparationService invoices;

    public PaymentDomainService(
        PaymentAttemptRepository payments,
        OrderRepository orders,
        InventoryReservationRepository reservations,
        ReconciliationRepository reconciliation,
        OrderHistoryRepository history,
        CheckoutDraftRepository drafts,
        CartRepository carts,
        NotificationService notifications,
        com.harf29.commerce.invoicing.InvoicePreparationService invoices
    ) {
        this.payments = payments;
        this.orders = orders;
        this.reservations = reservations;
        this.reconciliation = reconciliation;
        this.history = history;
        this.drafts = drafts;
        this.carts = carts;
        this.notifications = notifications;
        this.invoices = invoices;
    }

    @Transactional
    public CaptureOutcome recordCapture(
        String attemptKey,
        String provider,
        String providerAttemptId,
        String captureReference,
        BigDecimal amount,
        String currency
    ) {
        PaymentAttempt found = payments.findByKey(attemptKey)
            .orElseThrow(() -> new OrderException(HttpStatus.NOT_FOUND, "Ödeme denemesi bulunamadı."));
        PaymentAttempt attempt = payments.lock(found.id());

        if ("CAPTURED".equals(attempt.status()) || "LATE_CAPTURED".equals(attempt.status())) {
            if (attempt.captureReference() != null
                && attempt.captureReference().equals(captureReference)) {
                var order = orders.lock(attempt.orderId());
                return outcome(order, attempt, true);
            }
            throw new OrderException(HttpStatus.CONFLICT, "Ödeme denemesi zaten sonuçlandı.");
        }

        if (captureReference == null || captureReference.isBlank()) {
            throw new OrderException(HttpStatus.BAD_REQUEST, "Capture reference zorunludur.");
        }
        if (amount == null || amount.compareTo(attempt.amount()) != 0
            || currency == null || !currency.equals(attempt.currency())) {
            throw new OrderException(HttpStatus.CONFLICT, "Ödeme tutarı veya para birimi siparişle eşleşmiyor.");
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        var order = orders.lock(attempt.orderId());
        reservations.expireOrderIfDue(order.id(), now);

        boolean reservationValid = "AWAITING_PAYMENT".equals(order.status())
            && reservations.allHeldAndUnexpired(order.id(), now);

        if (reservationValid) {
            payments.markCaptured(
                attempt.id(),
                provider,
                providerAttemptId,
                captureReference
            );
            reservations.consume(order.id(), now);
            orders.markPaid(order.id(), now);
            invoices.preparePaid(order.id(), null);
            history.addEvent(
                order.id(),
                "PAYMENT_CAPTURED",
                "PROVIDER",
                "Ödeme doğrulandı.",
                "{}"
            );
            notifications.enqueueOrderEvent(
                order.id(),
                "ORDER_PAID",
                "PAID",
                Map.of("amount", attempt.amount(), "currency", attempt.currency())
            );
            closeCheckoutAndClearCart(order.checkoutDraftId(), now);
        } else {
            reservations.expireAllHeld(order.id(), now);
            payments.markLateCaptured(
                attempt.id(),
                provider,
                providerAttemptId,
                captureReference
            );
            boolean movedToReview = orders.markPaymentReview(order.id(), now);
            reconciliation.enqueue(order.id(), attempt.id(), LATE_PAYMENT_REASON);
            history.addEvent(
                order.id(),
                "PAYMENT_REVIEW",
                "SYSTEM",
                "Ödeme rezervasyon süresi sonrasında geldi; operasyon kontrolüne alındı.",
                "{}"
            );
            if (movedToReview) {
                notifications.enqueueOrderEvent(
                    order.id(),
                    "ORDER_PAYMENT_REVIEW",
                    "PAYMENT_REVIEW",
                    Map.of("amount", attempt.amount(), "currency", attempt.currency())
                );
            }
            closeCheckoutAndClearCart(order.checkoutDraftId(), now);
        }

        var updatedOrder = orders.lock(order.id());
        var updatedAttempt = payments.lock(attempt.id());
        return outcome(updatedOrder, updatedAttempt, false);
    }

    private void closeCheckoutAndClearCart(long checkoutDraftId, OffsetDateTime now) {
        drafts.findById(checkoutDraftId).ifPresent(draft -> {
            carts.clear(draft.cartId());
            drafts.close(checkoutDraftId, now);
        });
    }

    private CaptureOutcome outcome(
        OrderRepository.OrderRow order,
        PaymentAttempt attempt,
        boolean replay
    ) {
        return new CaptureOutcome(
            order.orderKey(),
            order.status(),
            attempt.attemptKey(),
            attempt.status(),
            replay,
            "PAYMENT_REVIEW".equals(order.status())
        );
    }

    public record CaptureOutcome(
        String orderKey,
        String orderStatus,
        String paymentAttemptKey,
        String paymentStatus,
        boolean idempotentReplay,
        boolean reconciliationRequired
    ) {}
}
