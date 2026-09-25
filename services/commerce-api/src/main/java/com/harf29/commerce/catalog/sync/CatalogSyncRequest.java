package com.harf29.commerce.catalog.sync;

public record CatalogSyncRequest(
    CatalogSyncMode mode,
    String watermark,
    String cursor
) {
    public CatalogSyncRequest {
        if (mode == null) {
            throw new IllegalArgumentException("mode is required.");
        }
    }
}
