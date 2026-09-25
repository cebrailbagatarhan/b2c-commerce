package com.harf29.commerce.search;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "search.index.worker", name = "enabled", havingValue = "true")
public class SearchIndexScheduledWorker {
    private final SearchIndexOutboxWorker worker;
    private final String workerId = "search-" + UUID.randomUUID();

    public SearchIndexScheduledWorker(SearchIndexOutboxWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${search.index.worker.poll-delay-ms:3000}")
    public void poll() {
        while (worker.runOnce(workerId)) {
            // Drain ready outbox entries before sleeping.
        }
    }
}
