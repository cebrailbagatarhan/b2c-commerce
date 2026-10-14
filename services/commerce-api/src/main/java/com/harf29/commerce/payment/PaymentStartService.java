package com.harf29.commerce.payment;

import com.harf29.commerce.order.OrderRepository;
import com.harf29.commerce.order.OrderRepository.OrderRow;
import com.harf29.commerce.order.PaymentAttemptRepository;
import com.harf29.commerce.order.PaymentAttemptRepository.PaymentAttempt;
import com.harf29.commerce.payment.PaymentGateway.EventStatus;
import com.harf29.commerce.payment.PaymentGateway.PaymentSession;
import com.harf29.commerce.payment.PaymentGateway.SessionRequest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentStartService {
    private final PaymentGateway gateway;
    private final OrderRepository orders;
    private final PaymentAttemptRepository attempts;
    private final PaymentWebhookService webhooks;

    public PaymentStartService(
        PaymentGateway gateway,
        OrderRepository orders,
        PaymentAttemptRepository attempts,
        PaymentWebhookService webhooks
    ) {
        this.gateway = gateway;
        this.orders = orders;
        this.attempts = attempts;
        this.webhooks = webhooks;
    }

    public PaymentConfig config() {
        return new PaymentConfig(gateway.providerId(), gateway.enabled(), gateway instanceof FakePaymentGateway);
    }

    /**
     * Starts (or resumes) the hosted payment for the customer's own AWAITING_PAYMENT order.
     * The order row lock serializes concurrent starts; an open attempt is reused, so calling
     * this repeatedly never creates a second open attempt.
     */
    @Transactional
    public StartResult start(long accountId, String orderKey) {
        if (!gateway.enabled()) {
            throw new PaymentException(HttpStatus.CONFLICT, DisabledPaymentGateway.MESSAGE);
        }
        OrderRow found = orders.findOwned(accountId, orderKey)
            .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        OrderRow order = orders.lock(found.id());
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if ("PAID".equals(order.status())) {
            throw new PaymentException(HttpStatus.CONFLICT, "Bu sipariş zaten ödendi.");
        }
        if (!"AWAITING_PAYMENT".equals(order.status()) || !order.reservationExpiresAt().isAfter(now)) {
            throw new PaymentException(HttpStatus.CONFLICT, "Siparişin ödeme süresi doldu veya sipariş ödeme beklemiyor.");
        }

        PaymentAttempt latest = attempts.findByOrder(order.id())
            .orElseThrow(() -> new PaymentException(HttpStatus.CONFLICT, "Ödeme denemesi bulunamadı."));
        PaymentAttempt attempt = latest;
        if (Set.of("FAILED", "CANCELLED").contains(latest.status())) {
            attempt = attempts.createNext(
                "pay_" + UUID.randomUUID(), order.id(), latest.attemptNo() + 1, order.grandTotal(), order.currency()
            );
        } else if (!Set.of("CREATED", "PENDING_PROVIDER").contains(latest.status())) {
            throw new PaymentException(HttpStatus.CONFLICT, "Ödeme denemesi zaten sonuçlandı.");
        }
        if (!"UNASSIGNED".equals(attempt.provider()) && !gateway.providerId().equals(attempt.provider())) {
            throw new PaymentException(HttpStatus.CONFLICT, "Ödeme denemesi başka bir sağlayıcıyla başlatılmış.");
        }

        PaymentSession session = gateway.createSession(new SessionRequest(
            attempt.attemptKey(),
            order.orderKey(),
            attempt.amount(),
            attempt.currency(),
            "/odeme/sonuc?siparis=" + order.orderKey()
        ));
        attempts.assignSession(attempt.id(), gateway.providerId(), session.providerReference());
        return new StartResult(
            order.orderKey(),
            attempt.attemptKey(),
            gateway.providerId(),
            session.redirectUrl(),
            gateway instanceof FakePaymentGateway,
            order.reservationExpiresAt()
        );
    }

    /** Demo only: makes the fake provider deliver a signed webhook for the chosen outcome. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public DemoResult demoOutcome(long accountId, String orderKey, String outcome) {
        if (!(gateway instanceof FakePaymentGateway fake)) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "Demo ödeme etkin değil.");
        }
        EventStatus status;
        try {
            status = EventStatus.valueOf(outcome == null ? "" : outcome.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "Geçersiz demo sonucu.");
        }
        OrderRow order = orders.findOwned(accountId, orderKey)
            .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "Sipariş bulunamadı."));
        PaymentAttempt attempt = attempts.findByOrder(order.id())
            .orElseThrow(() -> new PaymentException(HttpStatus.CONFLICT, "Ödeme denemesi bulunamadı."));
        if (!FakePaymentGateway.ID.equals(attempt.provider()) || attempt.providerAttemptId() == null) {
            throw new PaymentException(HttpStatus.CONFLICT, "Önce ödemeyi başlatın.");
        }
        var notification = fake.notification(
            attempt.providerAttemptId(),
            order.orderKey(),
            attempt.attemptKey(),
            attempt.amount(),
            attempt.currency(),
            status
        );
        var result = webhooks.handle(FakePaymentGateway.ID, notification.body(), notification.headers());
        return new DemoResult(result.outcome(), result.duplicate());
    }

    public record PaymentConfig(String provider, boolean enabled, boolean demo) {}

    public record StartResult(
        String orderKey,
        String paymentAttemptKey,
        String provider,
        String redirectUrl,
        boolean demo,
        OffsetDateTime expiresAt
    ) {}

    public record DemoResult(String outcome, boolean duplicate) {}
}
