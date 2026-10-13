package com.harf29.commerce.catalog;

import java.io.Serializable;
import java.time.OffsetDateTime;
import java.util.List;

/** Slug + last-modified listing used only to build sitemap.xml; carries no price/stock data. */
public record PublicCatalogSitemap(List<Entry> categories, List<Entry> products) implements Serializable {
    public PublicCatalogSitemap {
        categories = List.copyOf(categories);
        products = List.copyOf(products);
    }

    public record Entry(String slug, OffsetDateTime updatedAt) implements Serializable {}
}
