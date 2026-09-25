package com.harf29.commerce.search;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SearchIndexDocumentRepository {
    private final JdbcTemplate jdbc;

    public SearchIndexDocumentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<SearchIndexDocument> findPublicById(long productId) {
        List<BaseRow> rows = jdbc.query("""
            select p.id,
                   p.slug,
                   p.name,
                   p.description,
                   b.slug as brand_slug,
                   b.name as brand_name,
                   min(s.public_price) as min_price,
                   max(s.public_price) as max_price,
                   p.published_at
            from catalog_products p
            left join catalog_brands b on b.id = p.brand_id
            join catalog_skus s on s.product_id = p.id
            where p.id = ?
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
              and s.is_active = true
              and s.public_price is not null
            group by p.id, p.slug, p.name, p.description, b.slug, b.name, p.published_at
            """,
            (rs, rowNum) -> new BaseRow(
                rs.getLong("id"),
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("brand_slug"),
                rs.getString("brand_name"),
                rs.getBigDecimal("min_price"),
                rs.getBigDecimal("max_price"),
                rs.getObject("published_at", OffsetDateTime.class)
            ),
            productId
        );

        return rows.stream().findFirst().map(this::hydrate);
    }

    public List<Long> publicIdsAfter(long lastId, int limit) {
        return jdbc.query("""
            select p.id
            from catalog_products p
            where p.id > ?
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
              and exists (
                select 1 from catalog_skus s
                where s.product_id = p.id
                  and s.is_active = true
                  and s.public_price is not null
              )
            order by p.id
            limit ?
            """,
            (rs, rowNum) -> rs.getLong("id"),
            lastId,
            limit
        );
    }

    private SearchIndexDocument hydrate(BaseRow row) {
        List<String> categories = jdbc.query("""
            select c.slug
            from catalog_product_categories pc
            join catalog_categories c on c.id = pc.category_id
            where pc.product_id = ? and c.is_active = true
            order by pc.is_primary desc, pc.sort_order, c.id
            """,
            (rs, rowNum) -> rs.getString("slug"),
            row.id()
        );

        List<SkuRow> skus = jdbc.query("""
            select id, sku_code, barcode
            from catalog_skus
            where product_id = ?
              and is_active = true
              and public_price is not null
            order by id
            """,
            (rs, rowNum) -> new SkuRow(
                rs.getLong("id"),
                rs.getString("sku_code"),
                rs.getString("barcode")
            ),
            row.id()
        );

        List<String> skuCodes = skus.stream().map(SkuRow::skuCode).filter(value -> value != null && !value.isBlank()).toList();
        List<String> barcodes = skus.stream().map(SkuRow::barcode).filter(value -> value != null && !value.isBlank()).toList();

        Map<String, LinkedHashSet<String>> mutableAttributes = new LinkedHashMap<>();
        jdbc.query("""
            select a.code, pav.value_text
            from catalog_product_attribute_values pav
            join catalog_attributes a on a.id = pav.attribute_id
            where pav.product_id = ?
            order by a.sort_order, a.id
            """,
            rs -> {
                mutableAttributes.computeIfAbsent(rs.getString("code"), ignored -> new LinkedHashSet<>())
                    .add(rs.getString("value_text"));
            },
            row.id()
        );

        for (SkuRow sku : skus) {
            jdbc.query("""
                select a.code, o.code as option_code, o.label
                from catalog_sku_option_values sov
                join catalog_attributes a on a.id = sov.attribute_id
                join catalog_attribute_options o on o.id = sov.option_id
                where sov.sku_id = ?
                order by a.sort_order, a.id, o.sort_order, o.id
                """,
                rs -> {
                    LinkedHashSet<String> values =
                        mutableAttributes.computeIfAbsent(rs.getString("code"), ignored -> new LinkedHashSet<>());
                    values.add(rs.getString("option_code"));
                    values.add(rs.getString("label"));
                },
                sku.id()
            );
        }

        Map<String, List<String>> attributes = new LinkedHashMap<>();
        mutableAttributes.forEach((key, values) -> attributes.put(key, new ArrayList<>(values)));

        return new SearchIndexDocument(
            row.id(),
            row.slug(),
            row.name(),
            row.description(),
            row.brandSlug(),
            row.brandName(),
            categories,
            skuCodes,
            barcodes,
            row.minPrice(),
            row.maxPrice(),
            attributes,
            row.publishedAt().toInstant()
        );
    }

    private record BaseRow(
        long id,
        String slug,
        String name,
        String description,
        String brandSlug,
        String brandName,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        OffsetDateTime publishedAt
    ) {}

    private record SkuRow(long id, String skuCode, String barcode) {}
}
