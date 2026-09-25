package com.harf29.commerce.catalog;

import java.io.Serializable;
import java.util.List;

public record PublicCatalogPage(
    List<PublicCatalogProductSummary> items,
    int page,
    int size,
    long totalItems,
    int totalPages
) implements Serializable {
    public PublicCatalogPage {
        items = List.copyOf(items);
    }
}
