package com.harf29.commerce.catalog.sync;

import com.harf29.commerce.jobs.DurableJob;
import com.harf29.commerce.jobs.DurableJobQueue;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CatalogSyncJobWorker {
    private final DurableJobQueue jobs;
    private final CatalogSyncService syncService;
    private final Duration lockTimeout;
    private final Duration baseBackoff;
    private final Duration maxBackoff;

    public CatalogSyncJobWorker(
        DurableJobQueue jobs,
        CatalogSyncService syncService,
        @Value("${catalog.sync.worker.lock-timeout-seconds:120}") long lockTimeoutSeconds,
        @Value("${catalog.sync.worker.base-backoff-seconds:5}") long baseBackoffSeconds,
        @Value("${catalog.sync.worker.max-backoff-seconds:300}") long maxBackoffSeconds
    ) {
        this.jobs = jobs;
        this.syncService = syncService;
        this.lockTimeout = Duration.ofSeconds(lockTimeoutSeconds);
        this.baseBackoff = Duration.ofSeconds(baseBackoffSeconds);
        this.maxBackoff = Duration.ofSeconds(maxBackoffSeconds);
    }

    public boolean runOnce(String workerId) {
        jobs.recoverStale(CatalogSyncJobService.JOB_TYPE, lockTimeout);
        Optional<DurableJob> claimed = jobs.claimNext(CatalogSyncJobService.JOB_TYPE, workerId);
        if (claimed.isEmpty()) {
            return false;
        }

        DurableJob job = claimed.orElseThrow();
        try {
            CatalogSyncJobPayload payload = CatalogSyncJobPayload.fromJson(job.payload());
            syncService.sync(payload.mode());
            jobs.succeed(job.id(), workerId);
        } catch (RuntimeException exception) {
            jobs.fail(job, workerId, exception, backoff(job.attempts()));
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
