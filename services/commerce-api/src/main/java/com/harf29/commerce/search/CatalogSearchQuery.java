package com.harf29.commerce.search;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record CatalogSearchQuery(
    String query,
    List<String> categories,
    List<String> brands,
    BigDecimal minPrice,
    BigDecimal maxPrice,
    Map<String, List<String>> attributes,
    CatalogSearchSort sort,
    int page,
    int size
) {
    public CatalogSearchQuery {
        query = query == null ? "" : query.trim();
        categories = categories == null ? List.of() : List.copyOf(categories);
        brands = brands == null ? List.of() : List.copyOf(brands);
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
        sort = sort == null ? CatalogSearchSort.RELEVANCE : sort;

        if (query.length() > 120) {
            throw new IllegalArgumentException("Search query is too long.");
        }
        if (page < 0 || size < 1 || size > 60) {
            throw new IllegalArgumentException("Invalid search pagination.");
        }
        if (minPrice != null && minPrice.signum() < 0) {
            throw new IllegalArgumentException("minPrice cannot be negative.");
        }
        if (maxPrice != null && maxPrice.signum() < 0) {
            throw new IllegalArgumentException("maxPrice cannot be negative.");
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new IllegalArgumentException("minPrice cannot exceed maxPrice.");
        }
    }
}
