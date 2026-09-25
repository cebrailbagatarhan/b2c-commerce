package com.harf29.commerce.search;

import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

@Repository
public class SearchResultHydrator {
    private final JdbcTemplate jdbc;

    public SearchResultHydrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<PublicCatalogProductSummary> hydrate(List<Long> productIds) {
        if (productIds.isEmpty()) return List.of();

        String placeholders = String.join(",", java.util.Collections.nCopies(productIds.size(), "?"));
        String sql = """
            select p.id,
                   p.slug,
                   primary_category.slug as category_slug,
                   b.name as brand,
                   p.name,
                   p.description,
                   public_variant.public_price,
                   public_variant.currency,
                   image.cdn_url as image_url,
                   image.alt_text as image_alt
            from catalog_products p
            left join catalog_brands b on b.id = p.brand_id
            join lateral (
                select c.slug
                from catalog_product_categories pc
                join catalog_categories c on c.id = pc.category_id
                where pc.product_id = p.id and pc.is_primary = true and c.is_active = true
                order by pc.sort_order, c.id
                limit 1
            ) primary_category on true
            join lateral (
                select s.public_price, s.currency
                from catalog_skus s
                where s.product_id = p.id
                  and s.is_active = true
                  and s.public_price is not null
                order by s.public_price, s.id
                limit 1
            ) public_variant on true
            left join lateral (
                select i.cdn_url, i.alt_text
                from catalog_product_images i
                where i.product_id = p.id
                order by i.sort_order, i.id
                limit 1
            ) image on true
            where p.id in (%s)
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            """.formatted(placeholders);

        Map<Long, PublicCatalogProductSummary> rows = new LinkedHashMap<>();
        jdbc.query(
            sql,
            (RowCallbackHandler) rs -> rows.put(
                rs.getLong("id"),
                new PublicCatalogProductSummary(
                    rs.getString("slug"),
                    rs.getString("category_slug"),
                    rs.getString("brand"),
                    rs.getString("name"),
                    rs.getString("description"),
                    rs.getBigDecimal("public_price"),
                    rs.getString("currency"),
                    rs.getString("image_url"),
                    rs.getString("image_alt")
                )
            ),
            productIds.toArray()
        );

        return productIds.stream()
            .map(rows::get)
            .filter(java.util.Objects::nonNull)
            .toList();
    }
}
