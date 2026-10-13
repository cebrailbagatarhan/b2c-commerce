package com.harf29.commerce.catalog.sync;

import com.harf29.commerce.jobs.DurableJob;
import com.harf29.commerce.jobs.DurableJobQueue;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CatalogSyncJobWorker {
    private static final Logger log = LoggerFactory.getLogger(CatalogSyncJobWorker.class);

    private final ScheduledExecutorService heartbeats = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "catalog-sync-heartbeat");
        thread.setDaemon(true);
        return thread;
    });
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

    @PreDestroy
    void shutdownHeartbeats() {
        heartbeats.shutdownNow();
    }

    public boolean runOnce(String workerId) {
        jobs.recoverStale(CatalogSyncJobService.JOB_TYPE, lockTimeout);
        Optional<DurableJob> claimed = jobs.claimNext(CatalogSyncJobService.JOB_TYPE, workerId);
        if (claimed.isEmpty()) {
            return false;
        }

        DurableJob job = claimed.orElseThrow();
        AtomicBoolean ownershipLost = new AtomicBoolean(false);
        long intervalMillis = Math.max(1000L, lockTimeout.toMillis() / 3);
        ScheduledFuture<?> heartbeat = heartbeats.scheduleWithFixedDelay(() -> {
            try {
                if (!jobs.extendLease(job.id(), workerId)) {
                    ownershipLost.set(true);
                    log.warn("Catalog sync job {} lost its lease; heartbeat stopped.", job.id());
                    throw new IllegalStateException("lease lost"); // cancels further runs
                }
            } catch (IllegalStateException stop) {
                throw stop;
            } catch (RuntimeException exception) {
                log.warn("Catalog sync job {} heartbeat failed: {}", job.id(), exception.getClass().getSimpleName());
            }
        }, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);

        try {
            CatalogSyncJobPayload payload = CatalogSyncJobPayload.fromJson(job.payload());
            syncService.sync(payload.mode());
            heartbeat.cancel(false);
            acknowledge(() -> jobs.succeed(job.id(), workerId), job, ownershipLost);
        } catch (RuntimeException exception) {
            heartbeat.cancel(false);
            if (ownershipLost.get()) {
                log.warn("Catalog sync job {} failed after losing ownership ({}); leaving it to the new owner.",
                    job.id(), exception.getClass().getSimpleName());
            } else {
                acknowledge(() -> jobs.fail(job, workerId, exception, backoff(job.attempts())), job, ownershipLost);
            }
        } finally {
            heartbeat.cancel(false);
        }
        return true;
    }

    private void acknowledge(Runnable action, DurableJob job, AtomicBoolean ownershipLost) {
        try {
            action.run();
        } catch (IllegalStateException lost) {
            ownershipLost.set(true);
            log.warn("Catalog sync job {} acknowledgement skipped: ownership was lost.", job.id());
        }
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
