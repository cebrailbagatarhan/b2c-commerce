package com.harf29.commerce.catalog;

import java.math.BigDecimal;
import java.util.List;

public record PublicCatalogProduct(
    String slug,
    String name,
    String description,
    String brand,
    List<PublicCatalogImage> images,
    List<PublicCatalogVariant> variants
) {
    public record PublicCatalogImage(String url, String altText, int sortOrder) {}

    public record PublicCatalogVariant(
        String variantKey,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        String currency,
        BigDecimal stockQuantity,
        List<PublicCatalogOption> options,
        List<PublicCatalogImage> images
    ) {}

    public record PublicCatalogOption(String attributeCode, String optionCode, String label) {}
}
