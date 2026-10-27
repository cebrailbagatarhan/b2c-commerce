package com.harf29.commerce.salesfeed;

import java.math.BigDecimal;
import java.util.List;

/** One active SKU of a published product, exactly the public projection fields the feed may use. */
public record FeedRow(
    String productSlug,
    String productName,
    String description,
    String brand,
    String skuCode,
    String barcode,
    BigDecimal publicPrice,
    String currency,
    BigDecimal stockQuantity,
    String saleUnit,
    List<String> optionCodes,
    List<String> optionLabels,
    List<String> skuImages,
    List<String> productImages,
    String categoryPath
) {}
