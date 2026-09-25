package com.harf29.commerce.catalog;

import java.io.Serializable;
import java.math.BigDecimal;

public record PublicCatalogProductSummary(
    String slug,
    String categorySlug,
    String brand,
    String name,
    String description,
    BigDecimal publicPrice,
    String currency,
    String imageUrl,
    String imageAlt
) implements Serializable {}
