package com.harf29.commerce.catalog.sync;

public record CatalogBrandSnapshot(
    String externalId,
    String name
) {
    public CatalogBrandSnapshot {
        if (externalId == null || externalId.isBlank()) {
            throw new IllegalArgumentException("Brand externalId is required.");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Brand name is required.");
        }
    }
}
