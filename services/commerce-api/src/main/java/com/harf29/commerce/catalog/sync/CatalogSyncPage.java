package com.harf29.commerce.catalog.sync;

import java.util.List;

public record CatalogSyncPage(
    List<CatalogProductSnapshot> products,
    String nextCursor,
    String watermark,
    boolean complete
) {
    public CatalogSyncPage {
        products = products == null ? List.of() : List.copyOf(products);
        if (!complete && (nextCursor == null || nextCursor.isBlank())) {
            throw new IllegalArgumentException("Incomplete sync page must provide nextCursor.");
        }
    }

    public static CatalogSyncPage complete(List<CatalogProductSnapshot> products, String watermark) {
        return new CatalogSyncPage(products, null, watermark, true);
    }
}
