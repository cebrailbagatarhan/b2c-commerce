package com.harf29.commerce.payment;

import java.util.Map;
import org.springframework.http.HttpStatus;

/** Default gateway: fails clearly and never pretends a payment happened. */
public class DisabledPaymentGateway implements PaymentGateway {
    public static final String ID = "disabled";
    static final String MESSAGE = "Gerçek ödeme henüz kapalı.";
    static final String REFUND_MESSAGE = "Para iadesi sağlayıcısı henüz kapalı; iade ödemesi yapılamaz.";

    @Override
    public String providerId() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public PaymentSession createSession(SessionRequest request) {
        throw new PaymentException(HttpStatus.CONFLICT, MESSAGE);
    }

    @Override
    public NormalizedPaymentEvent verifyAndParse(byte[] rawBody, Map<String, String> headers) {
        throw new PaymentException(HttpStatus.NOT_FOUND, "Ödeme sağlayıcısı etkin değil.");
    }

    @Override
    public RefundResult refund(
        String captureReference, java.math.BigDecimal amount, String currency, String idempotencyKey
    ) {
        throw new PaymentException(HttpStatus.CONFLICT, REFUND_MESSAGE);
    }

    @Override
    public ProviderRefundState queryRefund(String idempotencyKey) {
        throw new PaymentException(HttpStatus.CONFLICT, REFUND_MESSAGE);
    }

    @Override
    public ProviderPaymentState queryStatus(String providerReference) {
        throw new PaymentException(HttpStatus.CONFLICT, MESSAGE);
    }
}
