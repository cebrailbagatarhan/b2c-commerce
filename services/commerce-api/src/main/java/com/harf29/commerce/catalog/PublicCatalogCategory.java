package com.harf29.commerce.catalog;

import java.io.Serializable;

public record PublicCatalogCategory(
    String slug,
    String name,
    String parentSlug,
    long productCount
) implements Serializable {}
