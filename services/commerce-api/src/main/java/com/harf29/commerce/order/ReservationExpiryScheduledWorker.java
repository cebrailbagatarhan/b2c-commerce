package com.harf29.commerce.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically expires unpaid orders whose stock reservation ran out.
 * Safe with several instances: the claim query uses FOR UPDATE SKIP LOCKED.
 */
@Component
@ConditionalOnProperty(
    prefix = "order.reservation-expiry.worker",
    name = "enabled",
    havingValue = "true",
    matchIfMissing = true
)
public class ReservationExpiryScheduledWorker {
    private static final Logger log = LoggerFactory.getLogger(ReservationExpiryScheduledWorker.class);

    private final ReservationExpiryService service;
    private final int batchSize;

    public ReservationExpiryScheduledWorker(
        ReservationExpiryService service,
        @Value("${order.reservation-expiry.worker.batch-size:50}") int batchSize
    ) {
        this.service = service;
        this.batchSize = Math.max(1, Math.min(batchSize, 500));
    }

    @Scheduled(
        fixedDelayString = "${order.reservation-expiry.worker.poll-delay-ms:30000}",
        initialDelayString = "${order.reservation-expiry.worker.initial-delay-ms:15000}"
    )
    public void poll() {
        try {
            int expired;
            do {
                expired = service.expireDue(batchSize);
                if (expired > 0) {
                    log.info("Expired {} unpaid orders with lapsed reservations", expired);
                }
            } while (expired >= batchSize);
        } catch (RuntimeException failure) {
            // A failed batch rolls back as a unit and is retried on the next poll.
            log.warn("Reservation expiry poll failed: {}", failure.getMessage());
        }
    }
}
