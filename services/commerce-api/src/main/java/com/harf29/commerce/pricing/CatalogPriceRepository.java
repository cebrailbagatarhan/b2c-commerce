package com.harf29.commerce.pricing;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CatalogPriceRepository {
    private final JdbcTemplate jdbc;

    public CatalogPriceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<SkuPrice> findSellableSku(String skuCode) {
        List<SkuPrice> rows = jdbc.query("""
            select s.id, s.sku_code, p.slug, p.name, s.public_price, s.vat_rate, s.stock_quantity
            from catalog_skus s
            join catalog_products p on p.id = s.product_id
            where s.sku_code = ?
              and s.is_active = true
              and s.public_price is not null
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            """,
            (rs, rowNum) -> new SkuPrice(
                rs.getLong("id"),
                rs.getString("sku_code"),
                rs.getString("slug"),
                rs.getString("name"),
                rs.getBigDecimal("public_price"),
                rs.getBigDecimal("vat_rate"),
                rs.getBigDecimal("stock_quantity")
            ),
            skuCode
        );
        return rows.stream().findFirst();
    }

    public boolean matchesTarget(SkuPrice sku, String targetScope, String targetKey) {
        if (targetScope == null || "ALL".equals(targetScope)) return true;
        if ("PRODUCT".equals(targetScope)) {
            return targetKey != null && targetKey.equals(sku.productSlug());
        }
        if ("CATEGORY".equals(targetScope)) {
            if (targetKey == null) return false;
            Integer count = jdbc.queryForObject("""
                select count(*)
                from catalog_skus s
                join catalog_product_categories pc on pc.product_id = s.product_id
                join catalog_categories c on c.id = pc.category_id
                where s.id = ? and c.slug = ? and c.is_active = true
                """, Integer.class, sku.skuId(), targetKey);
            return count != null && count > 0;
        }
        return false;
    }

    public record SkuPrice(
        long skuId,
        String skuCode,
        String productSlug,
        String productName,
        BigDecimal publicPrice,
        BigDecimal vatRate,
        BigDecimal stockQuantity
    ) {}
}
