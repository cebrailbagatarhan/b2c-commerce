package com.harf29.commerce.search;

import java.time.Instant;

public record SearchIndexOutboxEntry(
    long id,
    long productId,
    int attempts,
    int maxAttempts,
    Instant availableAt
) {}
