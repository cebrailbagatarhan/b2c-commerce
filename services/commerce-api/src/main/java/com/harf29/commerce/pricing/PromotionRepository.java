package com.harf29.commerce.pricing;

import com.harf29.commerce.pricing.PromotionEngine.Rule;
import com.harf29.commerce.pricing.PromotionEngine.Type;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read side of the promotion rules used by the pricing quote (the admin write side lives in marketing). */
@Repository
public class PromotionRepository {
    private final JdbcTemplate jdbc;

    public PromotionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Active rules inside their Europe/Istanbul-agnostic absolute window, in evaluation order. */
    public List<Rule> findActive() {
        return load("""
            where p.is_active = true and p.starts_at <= now() and p.ends_at > now()
            """);
    }

    public List<Rule> findActiveByType(Type type) {
        return load("""
            where p.is_active = true and p.starts_at <= now() and p.ends_at > now()
              and p.promo_type = '%s'
            """.formatted(type.name()));
    }

    private List<Rule> load(String where) {
        Map<Long, Rule> rules = new LinkedHashMap<>();
        Map<Long, Set<String>> keys = new LinkedHashMap<>();
        jdbc.query("""
            select p.id, p.name, p.promo_type, p.target_scope, p.percent_off, p.fixed_off,
                   p.threshold_gross, p.buy_quantity, p.pay_quantity, p.max_discount,
                   p.stackable_with_coupon, p.priority, t.target_key
            from pricing_promotions p
            left join pricing_promotion_targets t on t.promotion_id = p.id
            """ + where + """
            order by p.priority, p.id, t.target_key
            """, rs -> {
            long id = rs.getLong("id");
            Set<String> targets = keys.computeIfAbsent(id, ignored -> new HashSet<>());
            String key = rs.getString("target_key");
            if (key != null) targets.add(key);
            rules.computeIfAbsent(id, ignored -> {
                try {
                    return new Rule(
                        id,
                        rs.getString("name"),
                        Type.valueOf(rs.getString("promo_type")),
                        rs.getString("target_scope"),
                        targets,
                        rs.getBigDecimal("percent_off"),
                        rs.getBigDecimal("fixed_off"),
                        rs.getBigDecimal("threshold_gross"),
                        (Integer) rs.getObject("buy_quantity"),
                        (Integer) rs.getObject("pay_quantity"),
                        rs.getBigDecimal("max_discount"),
                        rs.getBoolean("stackable_with_coupon"),
                        rs.getInt("priority")
                    );
                } catch (java.sql.SQLException exception) {
                    throw new IllegalStateException(exception);
                }
            });
        });
        return List.copyOf(rules.values());
    }

    public Facets facets(long skuId) {
        List<String> brand = jdbc.queryForList("""
            select b.slug
            from catalog_skus s
            join catalog_products p on p.id = s.product_id
            join catalog_brands b on b.id = p.brand_id
            where s.id = ?
            """, String.class, skuId);
        List<String> categories = jdbc.queryForList("""
            with recursive covered(id, parent_id, slug) as (
                select c.id, c.parent_id, c.slug
                from catalog_skus s
                join catalog_product_categories pc on pc.product_id = s.product_id
                join catalog_categories c on c.id = pc.category_id
                where s.id = ? and c.is_active = true
                union
                select parent.id, parent.parent_id, parent.slug
                from covered
                join catalog_categories parent on parent.id = covered.parent_id
                where parent.is_active = true
            )
            select slug from covered
            """, String.class, skuId);
        return new Facets(brand.isEmpty() ? null : brand.getFirst(), Set.copyOf(categories));
    }

    /** Brand and categories of a published product, or empty when it is not publicly visible. */
    public java.util.Optional<Facets> facetsForPublishedProduct(String productSlug) {
        List<String> found = jdbc.queryForList("""
            select p.slug from catalog_products p
            where p.slug = ? and p.is_active = true and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            """, String.class, productSlug);
        if (found.isEmpty()) return java.util.Optional.empty();
        List<String> brand = jdbc.queryForList("""
            select b.slug from catalog_products p join catalog_brands b on b.id = p.brand_id where p.slug = ?
            """, String.class, productSlug);
        List<String> categories = jdbc.queryForList("""
            with recursive covered(id, parent_id, slug) as (
                select c.id, c.parent_id, c.slug from catalog_products p
                join catalog_product_categories pc on pc.product_id = p.id
                join catalog_categories c on c.id = pc.category_id
                where p.slug = ? and c.is_active = true
                union
                select parent.id, parent.parent_id, parent.slug
                from covered
                join catalog_categories parent on parent.id = covered.parent_id
                where parent.is_active = true
            )
            select slug from covered
            """, String.class, productSlug);
        return java.util.Optional.of(new Facets(brand.isEmpty() ? null : brand.getFirst(), Set.copyOf(categories)));
    }

    /**
     * {@code categorySlugs} holds the product's own active categories <em>and</em> their active ancestors, so a
     * promotion targeting a parent category covers every descendant. The walk stops at the first inactive
     * ancestor. Coupons keep the direct-membership rule ({@code CatalogPriceRepository.matchesTarget}).
     */
    public record Facets(String brandSlug, Set<String> categorySlugs) {}
}
