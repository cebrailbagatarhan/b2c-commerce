package com.harf29.commerce.search;

import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SearchIndexOutboxWorker {
    private final SearchIndexOutboxRepository outbox;
    private final SearchIndexDocumentRepository documents;
    private final ElasticsearchHttpClient elastic;
    private final ElasticsearchIndexManager indices;
    private final Duration lockTimeout;
    private final Duration baseBackoff;
    private final Duration maxBackoff;

    public SearchIndexOutboxWorker(
        SearchIndexOutboxRepository outbox,
        SearchIndexDocumentRepository documents,
        ElasticsearchHttpClient elastic,
        ElasticsearchIndexManager indices,
        @Value("${search.index.worker.lock-timeout-seconds:120}") long lockTimeoutSeconds,
        @Value("${search.index.worker.base-backoff-seconds:5}") long baseBackoffSeconds,
        @Value("${search.index.worker.max-backoff-seconds:300}") long maxBackoffSeconds
    ) {
        this.outbox = outbox;
        this.documents = documents;
        this.elastic = elastic;
        this.indices = indices;
        this.lockTimeout = Duration.ofSeconds(lockTimeoutSeconds);
        this.baseBackoff = Duration.ofSeconds(baseBackoffSeconds);
        this.maxBackoff = Duration.ofSeconds(maxBackoffSeconds);
    }

    public boolean runOnce(String workerId) {
        // Never claim events while search is disabled: they stay READY and are applied once enabled.
        if (!elastic.enabled()) return false;

        outbox.recoverStale(lockTimeout);
        Optional<SearchIndexOutboxEntry> claimed = outbox.claimNext(workerId);
        if (claimed.isEmpty()) return false;

        SearchIndexOutboxEntry entry = claimed.orElseThrow();
        try {
            Optional<SearchIndexDocument> document = documents.findPublicById(entry.productId());
            if (document.isPresent()) {
                indices.index(elastic.alias(), document.orElseThrow());
            } else {
                indices.delete(elastic.alias(), entry.productId());
            }
            outbox.succeed(entry.id(), workerId);
        } catch (SearchEngineUnavailableException exception) {
            if (exception.transientFailure()) {
                // Engine outage: back off without burning attempts and stop draining this poll.
                outbox.release(entry, workerId, exception, backoff(entry.attempts() + 1));
                return false;
            }
            outbox.fail(entry, workerId, exception, backoff(entry.attempts()));
        } catch (RuntimeException exception) {
            outbox.fail(entry, workerId, exception, backoff(entry.attempts()));
        }
        return true;
    }

    private Duration backoff(int attempt) {
        int exponent = Math.max(0, Math.min(20, attempt - 1));
        long multiplier = 1L << exponent;
        long millis;
        try {
            millis = Math.multiplyExact(baseBackoff.toMillis(), multiplier);
        } catch (ArithmeticException exception) {
            millis = maxBackoff.toMillis();
        }
        return Duration.ofMillis(Math.min(millis, maxBackoff.toMillis()));
    }
}
