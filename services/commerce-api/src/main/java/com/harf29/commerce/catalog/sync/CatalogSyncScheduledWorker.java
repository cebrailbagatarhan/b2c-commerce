package com.harf29.commerce.catalog.sync;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "catalog.sync.worker", name = "enabled", havingValue = "true")
public class CatalogSyncScheduledWorker {
    private final CatalogSyncJobWorker worker;
    private final String workerId = "catalog-" + UUID.randomUUID();

    public CatalogSyncScheduledWorker(CatalogSyncJobWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${catalog.sync.worker.poll-delay-ms:5000}")
    public void poll() {
        while (worker.runOnce(workerId)) {
            // Drain ready jobs before sleeping until the next poll.
        }
    }
}
