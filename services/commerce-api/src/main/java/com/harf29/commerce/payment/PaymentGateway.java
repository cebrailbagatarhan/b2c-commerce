package com.harf29.commerce.payment;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Provider-agnostic payment port. Card data never reaches this application: sessions are
 * hosted/tokenized at the provider and the customer is redirected there. A browser return
 * is never proof of payment; only a verified provider notification (or a server-side
 * status query) can capture an order.
 */
public interface PaymentGateway {
    /** Stable lower-case provider id used in the webhook path and stored on payment attempts. */
    String providerId();

    /** False for the disabled gateway: no session may be started and no webhook is accepted. */
    boolean enabled();

    /**
     * Creates (or idempotently re-creates) the hosted payment session for one attempt.
     * Implementations must be idempotent for the same {@link SessionRequest#attemptKey()}.
     */
    PaymentSession createSession(SessionRequest request);

    /**
     * Verifies the provider signature over the raw body and normalizes the notification.
     * Must throw {@link PaymentException} (401) when the signature is invalid and (400)
     * when the body cannot be understood. Must never log the body or secrets.
     */
    NormalizedPaymentEvent verifyAndParse(byte[] rawBody, Map<String, String> headers);

    /** Server-to-server status query used by reconciliation. */
    ProviderPaymentState queryStatus(String providerReference);

    record SessionRequest(
        String attemptKey,
        String orderKey,
        BigDecimal amount,
        String currency,
        String returnPath
    ) {}

    record PaymentSession(String providerReference, String redirectUrl) {}

    enum EventStatus { SUCCEEDED, FAILED, CANCELLED }

    record NormalizedPaymentEvent(
        String providerEventId,
        String providerPaymentReference,
        String orderKey,
        String attemptKey,
        BigDecimal amount,
        String currency,
        EventStatus status
    ) {}

    enum ProviderStatus { PENDING, SUCCEEDED, FAILED, CANCELLED, NOT_FOUND }

    record ProviderPaymentState(
        ProviderStatus status,
        String providerPaymentReference,
        String orderKey,
        String attemptKey,
        BigDecimal amount,
        String currency
    ) {}
}
