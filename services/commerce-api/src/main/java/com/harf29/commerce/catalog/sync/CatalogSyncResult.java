package com.harf29.commerce.catalog.sync;

public record CatalogSyncResult(
    long runId,
    String source,
    CatalogSyncMode mode,
    int seen,
    int created,
    int updated,
    int unchanged,
    int stale,
    String watermark
) {}
