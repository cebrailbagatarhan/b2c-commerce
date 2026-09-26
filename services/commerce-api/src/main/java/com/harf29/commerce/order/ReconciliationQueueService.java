package com.harf29.commerce.order;

import com.harf29.commerce.order.ReconciliationRepository.Job;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReconciliationQueueService {
    private final ReconciliationRepository repository;
    private final OrderProperties properties;

    public ReconciliationQueueService(
        ReconciliationRepository repository,
        OrderProperties properties
    ) {
        this.repository = repository;
        this.properties = properties;
    }

    @Transactional
    public Job claimNext(OffsetDateTime now) {
        return repository.claimNext(now).orElse(null);
    }

    @Transactional
    public void complete(long jobId) {
        repository.done(jobId);
    }

    @Transactional
    public void fail(Job job, String error, OffsetDateTime now) {
        int attempts = job.attempts();
        boolean dead = attempts >= Math.max(1, properties.getReconciliationMaxAttempts());
        long base = Math.max(1, properties.getReconciliationBaseBackoffSeconds());
        long max = Math.max(base, properties.getReconciliationMaxBackoffSeconds());
        long exponent = Math.min(20, Math.max(0, attempts - 1));
        long delay = Math.min(max, base * (1L << exponent));
        repository.retry(job.id(), now.plusSeconds(delay), error, dead);
    }
}
