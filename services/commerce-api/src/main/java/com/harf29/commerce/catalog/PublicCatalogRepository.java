package com.harf29.commerce.catalog;

import com.harf29.commerce.catalog.PublicCatalogProduct.PublicCatalogImage;
import com.harf29.commerce.catalog.PublicCatalogProduct.PublicCatalogOption;
import com.harf29.commerce.catalog.PublicCatalogProduct.PublicCatalogVariant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PublicCatalogRepository {
    private final JdbcTemplate jdbc;

    public PublicCatalogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<PublicCatalogProduct> findBySlug(String slug) {
        List<ProductRow> products = jdbc.query("""
            select p.id, p.slug, p.name, p.description, b.name as brand
            from catalog_products p
            left join catalog_brands b on b.id = p.brand_id
            where p.slug = ?
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            """,
            (rs, rowNum) -> new ProductRow(
                rs.getLong("id"),
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("brand")
            ),
            slug
        );

        if (products.isEmpty()) {
            return Optional.empty();
        }

        ProductRow product = products.getFirst();
        List<PublicCatalogImage> images = productImages(product.id());
        List<PublicCatalogVariant> variants = variants(product.id());

        return Optional.of(new PublicCatalogProduct(
            product.slug(),
            product.name(),
            product.description(),
            product.brand(),
            images,
            variants
        ));
    }

    private List<PublicCatalogImage> productImages(long productId) {
        return jdbc.query("""
            select cdn_url, alt_text, sort_order
            from catalog_product_images
            where product_id = ?
            order by sort_order, id
            """,
            (rs, rowNum) -> new PublicCatalogImage(
                rs.getString("cdn_url"),
                rs.getString("alt_text"),
                rs.getInt("sort_order")
            ),
            productId
        );
    }

    private List<PublicCatalogVariant> variants(long productId) {
        List<VariantRow> rows = jdbc.query("""
            select id, variant_key, sku_code, barcode, public_price, currency, stock_quantity
            from catalog_skus
            where product_id = ? and is_active = true
            order by id
            """,
            (rs, rowNum) -> new VariantRow(
                rs.getLong("id"),
                rs.getString("variant_key"),
                rs.getString("sku_code"),
                rs.getString("barcode"),
                rs.getBigDecimal("public_price"),
                rs.getString("currency"),
                rs.getBigDecimal("stock_quantity")
            ),
            productId
        );

        return rows.stream().map(row -> new PublicCatalogVariant(
            row.variantKey(),
            row.skuCode(),
            row.barcode(),
            row.publicPrice(),
            row.currency(),
            row.stockQuantity(),
            variantOptions(row.id()),
            skuImages(row.id())
        )).toList();
    }

    private List<PublicCatalogOption> variantOptions(long skuId) {
        return jdbc.query("""
            select a.code as attribute_code, o.code as option_code, o.label
            from catalog_sku_option_values v
            join catalog_attributes a on a.id = v.attribute_id
            join catalog_attribute_options o on o.id = v.option_id
            where v.sku_id = ?
            order by a.sort_order, a.id, o.sort_order, o.id
            """,
            (rs, rowNum) -> new PublicCatalogOption(
                rs.getString("attribute_code"),
                rs.getString("option_code"),
                rs.getString("label")
            ),
            skuId
        );
    }

    private List<PublicCatalogImage> skuImages(long skuId) {
        return jdbc.query("""
            select cdn_url, alt_text, sort_order
            from catalog_product_images
            where sku_id = ?
            order by sort_order, id
            """,
            (rs, rowNum) -> new PublicCatalogImage(
                rs.getString("cdn_url"),
                rs.getString("alt_text"),
                rs.getInt("sort_order")
            ),
            skuId
        );
    }

    private record ProductRow(long id, String slug, String name, String description, String brand) {}

    private record VariantRow(
        long id,
        String variantKey,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        String currency,
        BigDecimal stockQuantity
    ) {}
}
