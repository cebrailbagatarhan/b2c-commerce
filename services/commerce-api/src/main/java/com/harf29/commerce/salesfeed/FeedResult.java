package com.harf29.commerce.salesfeed;

import java.time.Instant;
import java.util.Map;

/** Rendered feed plus counters. Excluded rows are left out; warnings are included but flagged. */
public record FeedResult(
    byte[] xml,
    String etag,
    Instant generatedAt,
    int totalCandidates,
    int itemCount,
    boolean truncated,
    Map<String, Integer> excluded,
    Map<String, Integer> warnings
) {
    public int excludedCount() { return excluded.values().stream().mapToInt(Integer::intValue).sum(); }
}
