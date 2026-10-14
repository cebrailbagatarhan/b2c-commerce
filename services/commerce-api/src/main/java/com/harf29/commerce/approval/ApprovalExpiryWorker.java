package com.harf29.commerce.approval;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Expires open approval requests past their deadline. Cheap and idempotent; safe on every instance. */
@Component
public class ApprovalExpiryWorker {
    private static final Logger log = LoggerFactory.getLogger(ApprovalExpiryWorker.class);
    private final ApprovalService service;

    public ApprovalExpiryWorker(ApprovalService service) {
        this.service = service;
    }

    @Scheduled(
        fixedDelayString = "${approval.expiry-worker-delay-ms:60000}",
        initialDelayString = "${approval.expiry-worker-delay-ms:60000}"
    )
    public void run() {
        try {
            service.expireDue();
        } catch (RuntimeException exception) {
            log.warn("Onay süre dolumu turu başarısız: {}", exception.getClass().getSimpleName());
        }
    }
}
