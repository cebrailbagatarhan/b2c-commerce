package com.harf29.commerce.catalog;

import com.harf29.commerce.catalog.PublicCatalogProduct.PublicCatalogImage;
import com.harf29.commerce.catalog.PublicCatalogProduct.PublicCatalogOption;
import com.harf29.commerce.catalog.PublicCatalogProduct.PublicCatalogVideo;
import com.harf29.commerce.catalog.PublicCatalogProduct.PublicCatalogVariant;
import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PublicCatalogRepository {
    private final JdbcTemplate jdbc;

    public PublicCatalogRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<PublicCatalogCategory> categories() {
        return jdbc.query("""
            select c.slug,
                   c.name,
                   parent.slug as parent_slug,
                   count(distinct p.id) as product_count
            from catalog_categories c
            left join catalog_categories parent on parent.id = c.parent_id
            join catalog_product_categories pc on pc.category_id = c.id
            join catalog_products p on p.id = pc.product_id
            where c.is_active = true
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
              and exists (
                select 1 from catalog_skus s
                where s.product_id = p.id
                  and s.is_active = true
                  and s.public_price is not null
              )
            group by c.id, c.slug, c.name, parent.slug, c.sort_order
            order by c.sort_order, c.name, c.id
            """,
            (rs, rowNum) -> new PublicCatalogCategory(
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("parent_slug"),
                rs.getLong("product_count")
            )
        );
    }

    public Optional<PublicCatalogCategory> category(String slug) {
        return categories().stream().filter(category -> category.slug().equals(slug)).findFirst();
    }

    /** Upper bound keeps the response small; the sitemap protocol allows 50,000 URLs per file. */
    public static final int SITEMAP_PRODUCT_LIMIT = 40000;

    public PublicCatalogSitemap sitemap() {
        List<PublicCatalogSitemap.Entry> categoryEntries = jdbc.query("""
            with recursive hit as (
                select c.id, c.parent_id, max(greatest(c.updated_at, p.updated_at)) as updated_at
                from catalog_categories c
                join catalog_product_categories pc on pc.category_id = c.id
                join catalog_products p on p.id = pc.product_id
                where c.is_active = true
                  and p.is_active = true
                  and p.publication_status = 'PUBLISHED'
                  and p.published_at <= now()
                  and exists (
                    select 1 from catalog_skus s
                    where s.product_id = p.id and s.is_active = true and s.public_price is not null
                  )
                group by c.id, c.parent_id
            ), tree as (
                select id, parent_id, updated_at from hit
                union
                select c.id, c.parent_id, t.updated_at
                from catalog_categories c
                join tree t on c.id = t.parent_id
                where c.is_active = true
            )
            select c.slug, max(t.updated_at) as updated_at
            from tree t
            join catalog_categories c on c.id = t.id
            group by c.id, c.slug
            order by c.slug
            """,
            (rs, rowNum) -> new PublicCatalogSitemap.Entry(
                rs.getString("slug"), rs.getObject("updated_at", java.time.OffsetDateTime.class)));
        List<PublicCatalogSitemap.Entry> productEntries = jdbc.query("""
            select p.slug, greatest(p.updated_at, max(s.updated_at)) as updated_at
            from catalog_products p
            join catalog_skus s on s.product_id = p.id and s.is_active = true and s.public_price is not null
            where p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            group by p.id, p.slug, p.updated_at
            order by p.slug
            limit ?
            """,
            (rs, rowNum) -> new PublicCatalogSitemap.Entry(
                rs.getString("slug"), rs.getObject("updated_at", java.time.OffsetDateTime.class)),
            SITEMAP_PRODUCT_LIMIT);
        return new PublicCatalogSitemap(categoryEntries, productEntries);
    }

    public PublicCatalogPage products(int page, int size) {
        return page(null, page, size);
    }

    public PublicCatalogPage productsByCategory(String categorySlug, int page, int size) {
        return page(categorySlug, page, size);
    }

    public Optional<PublicCatalogProduct> findBySlug(String slug) {
        List<ProductRow> products = jdbc.query("""
            select p.id,
                   p.slug,
                   p.name,
                   p.description,
                   b.name as brand,
                   primary_category.slug as primary_category_slug
            from catalog_products p
            left join catalog_brands b on b.id = p.brand_id
            left join lateral (
                select c.slug
                from catalog_product_categories pc
                join catalog_categories c on c.id = pc.category_id
                where pc.product_id = p.id
                  and pc.is_primary = true
                  and c.is_active = true
                order by pc.sort_order, c.id
                limit 1
            ) primary_category on true
            where p.slug = ?
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
              and exists (
                select 1 from catalog_skus s
                where s.product_id = p.id
                  and s.is_active = true
                  and s.public_price is not null
              )
            """,
            (rs, rowNum) -> new ProductRow(
                rs.getLong("id"),
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("brand"),
                rs.getString("primary_category_slug")
            ),
            slug
        );

        if (products.isEmpty()) {
            return Optional.empty();
        }

        ProductRow product = products.getFirst();
        return Optional.of(new PublicCatalogProduct(
            product.slug(),
            product.name(),
            product.description(),
            product.brand(),
            product.primaryCategorySlug(),
            productImages(product.id()),
            productVideo(product.id()),
            variants(product.id())
        ));
    }

    public PublicCatalogPage campaignProducts(String scope, String key, int page, int size) {
        return page("CATEGORY".equals(scope) ? key : null, "PRODUCT".equals(scope) ? key : null, page, size);
    }

    private PublicCatalogPage page(String categorySlug, int page, int size) {
        return page(categorySlug, null, page, size);
    }

    /** Published, currently sellable products for the given slugs, in request order; others are dropped. */
    public List<PublicCatalogProductSummary> productsBySlugs(List<String> slugs) {
        if (slugs.isEmpty()) return List.of();
        PublicCatalogPage found = page(null, null, slugs, 0, slugs.size());
        java.util.Map<String, PublicCatalogProductSummary> bySlug = new java.util.HashMap<>();
        found.items().forEach(item -> bySlug.put(item.slug(), item));
        return slugs.stream().map(bySlug::get).filter(java.util.Objects::nonNull).toList();
    }

    private PublicCatalogPage page(String categorySlug, String productSlug, int page, int size) {
        return page(categorySlug, productSlug, null, page, size);
    }

    private PublicCatalogPage page(String categorySlug, String productSlug, List<String> slugs, int page, int size) {
        long offset = (long) page * size;
        String categoryPredicate = categorySlug == null ? "" : " and primary_category.slug = ? ";
        if (productSlug != null) categoryPredicate += " and p.slug = ? ";
        if (slugs != null) {
            categoryPredicate += " and p.slug in (" + String.join(",", java.util.Collections.nCopies(slugs.size(), "?")) + ") ";
        }
        List<Object> args = new ArrayList<>();
        if (categorySlug != null) args.add(categorySlug);
        if (productSlug != null) args.add(productSlug);
        if (slugs != null) args.addAll(slugs);

        String from = """
            from catalog_products p
            left join catalog_brands b on b.id = p.brand_id
            join lateral (
                select c.slug
                from catalog_product_categories pc
                join catalog_categories c on c.id = pc.category_id
                where pc.product_id = p.id
                  and pc.is_primary = true
                  and c.is_active = true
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
            where p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            """ + categoryPredicate;

        Long total = jdbc.queryForObject("select count(*) " + from, Long.class, args.toArray());
        args.add(size); args.add(offset);
        List<PublicCatalogProductSummary> items = jdbc.query("""
            select p.slug, primary_category.slug as category_slug, b.name as brand, p.name, p.description,
                   public_variant.public_price, public_variant.currency, image.cdn_url as image_url, image.alt_text as image_alt
            """ + from + " order by p.published_at desc, p.id desc limit ? offset ?",
            (rs, rowNum) -> summary(rs), args.toArray());

        long totalItems = total == null ? 0 : total;
        int totalPages = totalItems == 0 ? 0 : (int) Math.ceil((double) totalItems / size);
        return new PublicCatalogPage(items, page, size, totalItems, totalPages);
    }

    private PublicCatalogProductSummary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PublicCatalogProductSummary(
            rs.getString("slug"),
            rs.getString("category_slug"),
            rs.getString("brand"),
            rs.getString("name"),
            rs.getString("description"),
            rs.getBigDecimal("public_price"),
            rs.getString("currency"),
            rs.getString("image_url"),
            rs.getString("image_alt")
        );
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

    private PublicCatalogVideo productVideo(long productId) {
        return jdbc.query("""
            select id, duration_ms, width, height
            from catalog_media_assets
            where product_id = ? and media_kind = 'VIDEO'
            order by sort_order, id
            limit 1
            """,
            (rs, rowNum) -> new PublicCatalogVideo(
                "/api/v1/catalog/media/" + rs.getLong("id"),
                rs.getLong("duration_ms"),
                rs.getInt("width"),
                rs.getInt("height")
            ),
            productId
        ).stream().findFirst().orElse(null);
    }

    private List<PublicCatalogVariant> variants(long productId) {
        List<VariantRow> rows = jdbc.query("""
            select id, variant_key, sku_code, barcode, public_price, currency, stock_quantity,
                   sale_unit, package_quantity
            from catalog_skus
            where product_id = ?
              and is_active = true
              and public_price is not null
            order by public_price, id
            """,
            (rs, rowNum) -> new VariantRow(
                rs.getLong("id"),
                rs.getString("variant_key"),
                rs.getString("sku_code"),
                rs.getString("barcode"),
                rs.getBigDecimal("public_price"),
                rs.getString("currency"),
                rs.getBigDecimal("stock_quantity"),
                rs.getString("sale_unit"),
                rs.getBigDecimal("package_quantity")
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
            skuImages(row.id()),
            row.saleUnit(),
            row.packageQuantity()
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

    private record ProductRow(
        long id,
        String slug,
        String name,
        String description,
        String brand,
        String primaryCategorySlug
    ) {}

    private record VariantRow(
        long id,
        String variantKey,
        String skuCode,
        String barcode,
        BigDecimal publicPrice,
        String currency,
        BigDecimal stockQuantity,
        String saleUnit,
        BigDecimal packageQuantity
    ) {}
}
