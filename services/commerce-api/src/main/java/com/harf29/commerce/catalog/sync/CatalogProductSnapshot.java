package com.harf29.commerce.catalog.sync;

import java.time.Instant;
import java.util.List;

public record CatalogProductSnapshot(
    String erpProductId,
    String name,
    CatalogBrandSnapshot brand,
    boolean active,
    long sourceRevision,
    String externalVersion,
    Instant sourceUpdatedAt,
    List<CatalogSkuSnapshot> skus
) {
    public CatalogProductSnapshot {
        if (erpProductId == null || erpProductId.isBlank()) {
            throw new IllegalArgumentException("erpProductId is required.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name is required.");
        }
        if (sourceRevision < 0) {
            throw new IllegalArgumentException("sourceRevision cannot be negative.");
        }
        skus = skus == null ? List.of() : List.copyOf(skus);
    }
}
