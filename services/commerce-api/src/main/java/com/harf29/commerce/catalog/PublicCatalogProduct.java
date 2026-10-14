package com.harf29.commerce.catalog;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

public record PublicCatalogProduct(
    String slug,
    String name,
    String description,
    String brand,
    String primaryCategorySlug,
    List<PublicCatalogImage> images,
    PublicCatalogVideo video,
    List<PublicCatalogVariant> variants
) implements Serializable {
    public record PublicCatalogImage(String url, String altText, int sortOrder) implements Serializable {}
    public record PublicCatalogVideo(String url, long durationMs, int width, int height) implements Serializable {}

    public record PublicCatalogVariant(
        String variantKey,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        String currency,
        BigDecimal stockQuantity,
        List<PublicCatalogOption> options,
        List<PublicCatalogImage> images,
        /** Closed unit code (ADET, KUTU, ...); see SaleUnit. */
        String saleUnit,
        /** Items inside one sold unit; 1 unless saleUnit is a package unit. */
        BigDecimal packageQuantity
    ) implements Serializable {}

    public record PublicCatalogOption(String attributeCode, String optionCode, String label) implements Serializable {}
}
