package com.harf29.commerce.catalog.sync;

import java.math.BigDecimal;
import java.time.Instant;

public record CatalogSkuSnapshot(
    String erpSkuId,
    String skuCode,
    String variantKey,
    String barcode,
    String unit,
    String currency,
    BigDecimal vatRate,
    BigDecimal publicPrice,
    BigDecimal compareAtPrice,
    BigDecimal stockQuantity,
    boolean active,
    long sourceRevision,
    String externalVersion,
    Instant sourceUpdatedAt,
    /** Raw ERP stock when it was negative (stored as 0); null otherwise. Used for anomaly records only. */
    BigDecimal reportedNegativeStock
) {
    public CatalogSkuSnapshot(
        String erpSkuId, String skuCode, String variantKey, String barcode, String unit, String currency,
        BigDecimal vatRate, BigDecimal publicPrice, BigDecimal compareAtPrice, BigDecimal stockQuantity,
        boolean active, long sourceRevision, String externalVersion, Instant sourceUpdatedAt
    ) {
        this(erpSkuId, skuCode, variantKey, barcode, unit, currency, vatRate, publicPrice, compareAtPrice,
            stockQuantity, active, sourceRevision, externalVersion, sourceUpdatedAt, null);
    }

    public CatalogSkuSnapshot {
        requireText(erpSkuId, "erpSkuId");
        requireText(skuCode, "skuCode");
        requireText(variantKey, "variantKey");
        requireText(unit, "unit");
        requireText(currency, "currency");
        if (!"TRY".equals(currency)) {
            throw new IllegalArgumentException("Only TRY is supported by the current public catalog contract.");
        }
        if (vatRate == null || vatRate.signum() < 0 || vatRate.compareTo(new BigDecimal("100")) > 0) {
            throw new IllegalArgumentException("vatRate must be between 0 and 100.");
        }
        if (publicPrice != null && publicPrice.signum() < 0) {
            throw new IllegalArgumentException("publicPrice cannot be negative.");
        }
        if (compareAtPrice != null && compareAtPrice.signum() < 0) {
            throw new IllegalArgumentException("compareAtPrice cannot be negative.");
        }
        if (stockQuantity == null) {
            throw new IllegalArgumentException("stockQuantity is required.");
        }
        if (stockQuantity.signum() < 0) {
            // ERP stock can legitimately go negative (oversold); the public projection never does.
            reportedNegativeStock = stockQuantity;
            stockQuantity = BigDecimal.ZERO;
        }
        if (sourceRevision < 0) {
            throw new IllegalArgumentException("sourceRevision cannot be negative.");
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required.");
        }
    }
}
