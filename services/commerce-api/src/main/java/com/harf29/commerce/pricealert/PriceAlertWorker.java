package com.harf29.commerce.pricealert;

import com.harf29.commerce.notification.NotificationQueueService;
import java.util.Optional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PriceAlertWorker {
    private final PriceAlertProperties properties;
    private final PriceAlertProcessor processor;

    public PriceAlertWorker(PriceAlertProperties properties, PriceAlertProcessor processor) {
        this.properties = properties;
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${price-alert.worker-delay-ms:5000}")
    public void run() {
        if (!properties.isWorkerEnabled()) return;
        runOnce();
    }

    /** Drains up to one batch of due events; returns how many subscriptions were queued. */
    public int runOnce() {
        int queued = 0;
        int limit = Math.max(1, Math.min(properties.getBatchSize(), 100));
        for (int i = 0; i < limit; i++) {
            Optional<Long> claimed = processor.claim();
            if (claimed.isEmpty()) break;
            long id = claimed.get();
            if (id < 0) continue; // parked as DEAD
            try {
                queued += processor.process(id);
            } catch (RuntimeException exception) {
                processor.recordFailure(id, NotificationQueueService.sanitizeError(exception));
            }
        }
        return queued;
    }
}
