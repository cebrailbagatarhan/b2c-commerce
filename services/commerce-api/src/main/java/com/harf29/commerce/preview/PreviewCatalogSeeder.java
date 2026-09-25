package com.harf29.commerce.preview;

import java.math.BigDecimal;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(10)
@ConditionalOnProperty(prefix = "preview.catalog", name = "seed", havingValue = "true")
public class PreviewCatalogSeeder implements ApplicationRunner {
    private final JdbcTemplate jdbc;

    public PreviewCatalogSeeder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Long count = jdbc.queryForObject(
            "select count(*) from catalog_products where erp_product_id like 'PREVIEW-%'",
            Long.class
        );
        if (count != null && count > 0) return;

        long brand = id("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('preview-29harf', '29 Harf Preview', 'PREVIEW-BRAND')
            on conflict (erp_external_id) do update set name = excluded.name
            returning id
            """);

        long stationery = category("kirtasiye", "Kırtasiye", 10);
        long electronics = category("elektronik", "Elektronik", 20);
        long home = category("ev-yasam", "Ev & Yaşam", 30);

        product(
            brand, stationery,
            "PREVIEW-P-DEFTER", "daily-grid-defter", "Daily Grid Spiralli Defter",
            "Canlı önizleme için PostgreSQL katalog projection ürünü.",
            "PREVIEW-SKU-DEFTER", "PV-DEFTER-01", new BigDecimal("189.90"), new BigDecimal("12")
        );
        product(
            brand, stationery,
            "PREVIEW-P-KALEM", "soft-touch-kalem-seti", "Soft Touch Kalem Seti",
            "Kırtasiye kategorisi canlı test ürünü.",
            "PREVIEW-SKU-KALEM", "PV-KALEM-01", new BigDecimal("129.90"), new BigDecimal("20")
        );
        product(
            brand, electronics,
            "PREVIEW-P-KLAVYE", "compact-tr-klavye", "Compact TR Klavye",
            "Commerce API üzerinden gelen canlı test ürünü.",
            "PREVIEW-SKU-KLAVYE", "PV-KLAVYE-01", new BigDecimal("1399.00"), new BigDecimal("5")
        );
        product(
            brand, home,
            "PREVIEW-P-DUZEN", "masaustu-duzenleyici", "Masaüstü Düzenleyici",
            "Ev ve yaşam kategorisi canlı test ürünü.",
            "PREVIEW-SKU-DUZEN", "PV-DUZEN-01", new BigDecimal("349.90"), new BigDecimal("8")
        );
    }

    private long category(String slug, String name, int sort) {
        return id("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values (?, ?, ?, true)
            on conflict (slug) do update set name = excluded.name, is_active = true
            returning id
            """, slug, name, sort);
    }

    private void product(
        long brandId,
        long categoryId,
        String erpProductId,
        String slug,
        String name,
        String description,
        String erpSkuId,
        String skuCode,
        BigDecimal price,
        BigDecimal stock
    ) {
        long productId = id("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description, is_active,
                publication_status, published_at, source_revision, external_version
            )
            values (?, ?, ?, ?, ?, true, 'PUBLISHED', now() - interval '1 minute', 1, 'preview-v1')
            on conflict (erp_product_id) do update
            set slug = excluded.slug,
                brand_id = excluded.brand_id,
                name = excluded.name,
                description = excluded.description,
                is_active = true,
                publication_status = 'PUBLISHED',
                published_at = coalesce(catalog_products.published_at, now() - interval '1 minute'),
                updated_at = now()
            returning id
            """,
            erpProductId, slug, brandId, name, description
        );

        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            on conflict (product_id, category_id) do update set is_primary = true
            """, productId, categoryId);

        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active,
                source_revision, external_version
            )
            values (?, ?, ?, 'default', null, 'AD', 'TRY', 20.00, ?, ?, true, 1, 'preview-v1')
            on conflict (erp_sku_id) do update
            set public_price = excluded.public_price,
                stock_quantity = excluded.stock_quantity,
                is_active = true,
                updated_at = now()
            """,
            productId, erpSkuId, skuCode, price, stock
        );
    }

    private long id(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        if (value == null) throw new IllegalStateException("Preview seed did not return an id.");
        return value;
    }
}
