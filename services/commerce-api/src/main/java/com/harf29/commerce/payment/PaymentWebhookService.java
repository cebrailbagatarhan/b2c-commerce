package com.harf29.commerce.payment;

import com.harf29.commerce.order.PaymentAttemptRepository;
import com.harf29.commerce.order.PaymentAttemptRepository.PaymentAttempt;
import com.harf29.commerce.order.PaymentDomainService;
import com.harf29.commerce.order.PaymentDomainService.CaptureOutcome;
import com.harf29.commerce.payment.PaymentGateway.NormalizedPaymentEvent;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Single pipeline for provider notifications (webhook and admin re-query). Dedup row and
 * domain effect commit in one transaction, so a failure rolls both back and the provider
 * retries, while a replay of a committed event is a no-op.
 */
@Service
public class PaymentWebhookService {
    public static final String REASON_AMOUNT_MISMATCH = "AMOUNT_OR_CURRENCY_MISMATCH";
    public static final String REASON_DUPLICATE_CAPTURE = "DUPLICATE_PROVIDER_CAPTURE";

    private final PaymentGateway gateway;
    private final PaymentEventRepository events;
    private final PaymentAttemptRepository attempts;
    private final PaymentDomainService domain;
    private final TransactionTemplate tx;
    private final RefundExecutionService refunds;

    public PaymentWebhookService(
        PaymentGateway gateway,
        PaymentEventRepository events,
        PaymentAttemptRepository attempts,
        PaymentDomainService domain,
        PlatformTransactionManager transactionManager,
        RefundExecutionService refunds
    ) {
        this.refunds = refunds;
        this.gateway = gateway;
        this.events = events;
        this.attempts = attempts;
        this.domain = domain;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public ProcessResult handle(String provider, byte[] rawBody, Map<String, String> headers) {
        if (!gateway.enabled() || !gateway.providerId().equalsIgnoreCase(provider)) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "Ödeme sağlayıcısı etkin değil.");
        }
        var refundEvent = gateway.verifyAndParseRefund(rawBody, headers);
        if (refundEvent.isPresent()) {
            return refunds.processNotification(gateway.providerId(), refundEvent.get(), sha256(rawBody));
        }
        NormalizedPaymentEvent event = gateway.verifyAndParse(rawBody, headers);
        return process(event, "WEBHOOK", sha256(rawBody));
    }

    public ProcessResult process(NormalizedPaymentEvent event, String source, String payloadHash) {
        String provider = gateway.providerId();
        return tx.execute(status -> processInTransaction(provider, event, source, payloadHash));
    }

    private ProcessResult processInTransaction(
        String provider,
        NormalizedPaymentEvent event,
        String source,
        String payloadHash
    ) {
        if (!events.insertReceived(provider, event, source, payloadHash)) {
            return new ProcessResult("DUPLICATE", true, null);
        }

        PaymentAttempt attempt = attempts.findByKey(event.attemptKey()).orElse(null);
        if (attempt == null) {
            return finish(provider, event, null, "IGNORED_UNKNOWN_ATTEMPT");
        }
        String orderKey = events.orderKeyOf(attempt.orderId()).orElse(null);
        if (orderKey == null || !orderKey.equals(event.orderKey())) {
            return finish(provider, event, attempt.id(), "IGNORED_ORDER_MISMATCH");
        }
        if (!provider.equals(attempt.provider())) {
            return finish(provider, event, attempt.id(), "IGNORED_PROVIDER_MISMATCH");
        }

        String outcome;
        String orderStatus = null;
        switch (event.status()) {
            case SUCCEEDED -> {
                boolean alreadyCaptured = Set.of("CAPTURED", "LATE_CAPTURED").contains(attempt.status());
                boolean sameReference = event.providerPaymentReference().equals(attempt.captureReference());
                boolean amountMatches = event.amount() != null
                    && event.amount().compareTo(attempt.amount()) == 0
                    && attempt.currency().equals(event.currency());
                if (alreadyCaptured && !sameReference) {
                    CaptureOutcome flagged = domain.flagForReview(
                        attempt.attemptKey(), REASON_DUPLICATE_CAPTURE, provider
                    );
                    outcome = "DUPLICATE_CAPTURE_REVIEW";
                    orderStatus = flagged.orderStatus();
                } else if (!alreadyCaptured && !amountMatches) {
                    CaptureOutcome flagged = domain.flagForReview(
                        attempt.attemptKey(), REASON_AMOUNT_MISMATCH, provider
                    );
                    outcome = "AMOUNT_MISMATCH_REVIEW";
                    orderStatus = flagged.orderStatus();
                } else {
                    CaptureOutcome captured = domain.recordCapture(
                        attempt.attemptKey(),
                        provider,
                        attempt.providerAttemptId(),
                        event.providerPaymentReference(),
                        event.amount(),
                        event.currency()
                    );
                    orderStatus = captured.orderStatus();
                    outcome = captured.idempotentReplay()
                        ? "CAPTURE_REPLAY"
                        : captured.reconciliationRequired() ? "LATE_CAPTURE_REVIEW" : "CAPTURED";
                }
            }
            case FAILED, CANCELLED -> {
                boolean cancelled = event.status() == PaymentGateway.EventStatus.CANCELLED;
                boolean applied = domain.recordFailure(
                    attempt.attemptKey(),
                    cancelled,
                    cancelled ? "PROVIDER_CANCELLED" : "PROVIDER_DECLINED"
                );
                outcome = applied ? (cancelled ? "CANCELLED" : "FAILED") : "IGNORED_ALREADY_FINAL";
            }
            default -> throw new IllegalStateException("Unhandled status");
        }
        return finish(provider, event, attempt.id(), outcome, orderStatus);
    }

    private ProcessResult finish(String provider, NormalizedPaymentEvent event, Long attemptId, String outcome) {
        return finish(provider, event, attemptId, outcome, null);
    }

    private ProcessResult finish(
        String provider,
        NormalizedPaymentEvent event,
        Long attemptId,
        String outcome,
        String orderStatus
    ) {
        events.finish(provider, event.providerEventId(), attemptId, outcome);
        return new ProcessResult(outcome, false, orderStatus);
    }

    public static String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static String sha256(String value) {
        return sha256(value.getBytes(StandardCharsets.UTF_8));
    }

    public record ProcessResult(String outcome, boolean duplicate, String orderStatus) {}
}
