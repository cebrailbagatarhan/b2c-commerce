package com.harf29.commerce.search;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public record SearchIndexDocument(
    long productId,
    String slug,
    String name,
    String description,
    String brandSlug,
    String brandName,
    List<String> categorySlugs,
    List<String> skuCodes,
    List<String> barcodes,
    BigDecimal minPrice,
    BigDecimal maxPrice,
    Map<String, List<String>> attributes,
    Instant publishedAt
) {
    public SearchIndexDocument {
        categorySlugs = List.copyOf(categorySlugs);
        skuCodes = List.copyOf(skuCodes);
        barcodes = List.copyOf(barcodes);
        attributes = Map.copyOf(attributes);
    }
}
