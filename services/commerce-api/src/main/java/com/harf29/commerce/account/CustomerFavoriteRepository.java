package com.harf29.commerce.account;

import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CustomerFavoriteRepository {
    private final JdbcTemplate jdbc;

    public CustomerFavoriteRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean add(long accountId, String productSlug) {
        Long productId = publicProductId(productSlug);
        if (productId == null) return false;
        jdbc.update("""
            insert into customer_favorites(account_id, product_id)
            values (?, ?)
            on conflict do nothing
            """,
            accountId,
            productId
        );
        return true;
    }

    public boolean remove(long accountId, String productSlug) {
        return jdbc.update("""
            delete from customer_favorites f
            using catalog_products p
            where f.account_id = ?
              and f.product_id = p.id
              and p.slug = ?
            """,
            accountId,
            productSlug
        ) > 0;
    }

    public List<PublicCatalogProductSummary> list(long accountId) {
        return jdbc.query("""
            select p.slug,
                   primary_category.slug as category_slug,
                   b.name as brand,
                   p.name,
                   p.description,
                   public_variant.public_price,
                   public_variant.currency,
                   image.cdn_url as image_url,
                   image.alt_text as image_alt
            from customer_favorites f
            join catalog_products p on p.id = f.product_id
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
                where s.product_id = p.id and s.is_active = true and s.public_price is not null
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
            where f.account_id = ?
              and p.is_active = true
              and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            order by f.created_at desc, p.id desc
            """,
            (rs, rowNum) -> new PublicCatalogProductSummary(
                rs.getString("slug"),
                rs.getString("category_slug"),
                rs.getString("brand"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBigDecimal("public_price"),
                rs.getString("currency"),
                rs.getString("image_url"),
                rs.getString("image_alt")
            ),
            accountId
        );
    }

    private Long publicProductId(String slug) {
        List<Long> ids = jdbc.query("""
            select p.id
            from catalog_products p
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
            (rs, rowNum) -> rs.getLong("id"),
            slug
        );
        return ids.stream().findFirst().orElse(null);
    }
}
