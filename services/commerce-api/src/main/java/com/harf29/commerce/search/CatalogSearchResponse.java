package com.harf29.commerce.search;

import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import java.util.List;

public record CatalogSearchResponse(
    List<PublicCatalogProductSummary> items,
    int page,
    int size,
    long totalItems,
    int totalPages,
    String source,
    List<String> suggestions
) {
    public CatalogSearchResponse {
        items = List.copyOf(items);
        suggestions = List.copyOf(suggestions);
    }
}
