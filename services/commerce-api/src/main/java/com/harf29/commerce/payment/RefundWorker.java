package com.harf29.commerce.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Retries refunds, recovers unknown outcomes (query by idempotency key before any resend) and polls
 * refunds the provider left PENDING. Off by default (PAYMENT_REFUND_WORKER_ENABLED); does nothing
 * while the payment gateway is disabled. Safe on several instances (SKIP LOCKED + lease).
 */
@Component
public class RefundWorker {
    private static final Logger log = LoggerFactory.getLogger(RefundWorker.class);
    private final PaymentProperties properties;
    private final RefundExecutionService execution;

    public RefundWorker(PaymentProperties properties, RefundExecutionService execution) {
        this.properties = properties;
        this.execution = execution;
    }

    @Scheduled(
        fixedDelayString = "${payment.refund.worker-delay-ms:5000}",
        initialDelayString = "${payment.refund.worker-initial-delay-ms:5000}"
    )
    public void run() {
        if (!properties.getRefund().isWorkerEnabled()) return;
        try {
            execution.runDue();
        } catch (RuntimeException exception) {
            log.warn("İade işçisi turu başarısız: {}", exception.getClass().getSimpleName());
        }
    }
}
