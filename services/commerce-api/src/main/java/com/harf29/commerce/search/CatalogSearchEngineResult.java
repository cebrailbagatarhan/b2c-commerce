package com.harf29.commerce.search;

import java.util.List;

public record CatalogSearchEngineResult(
    List<Long> productIds,
    long totalItems,
    List<String> suggestions
) {
    public CatalogSearchEngineResult {
        productIds = List.copyOf(productIds);
        suggestions = List.copyOf(suggestions);
    }
}
