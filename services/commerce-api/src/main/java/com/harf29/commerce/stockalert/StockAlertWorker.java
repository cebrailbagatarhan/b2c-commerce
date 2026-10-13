package com.harf29.commerce.stockalert;

import com.harf29.commerce.notification.NotificationQueueService;
import java.util.Optional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class StockAlertWorker {
    private final StockAlertProperties properties;
    private final StockAlertProcessor processor;

    public StockAlertWorker(StockAlertProperties properties, StockAlertProcessor processor) {
        this.properties = properties;
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${stock-alert.worker-delay-ms:5000}")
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
