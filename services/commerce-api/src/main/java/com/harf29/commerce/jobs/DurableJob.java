package com.harf29.commerce.jobs;

import java.time.Instant;

public record DurableJob(
    long id,
    String jobType,
    String businessKey,
    String payload,
    String status,
    int attempts,
    int maxAttempts,
    Instant availableAt,
    Instant lockedAt,
    String lockedBy,
    String lastError
) {}
