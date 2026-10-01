package com.harf29.commerce.marketing;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Shared visibility rules for public collection routes and editorial links. */
@Repository
public class CollectionVisibility {
    static final String FROM = """
        from marketing_campaigns mc left join pricing_coupons pc on pc.id = mc.coupon_id
        where mc.status = 'ACTIVE' and mc.ends_at > now()
          and mc.starts_at <= now() + interval '7 days'
          and (mc.coupon_id is null or (pc.is_active and pc.ends_at > now()
               and (pc.max_uses is null or pc.used_count < pc.max_uses)))
        """;

    private final JdbcTemplate jdbc;

    public CollectionVisibility(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isVisible(String slug) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "select exists(select 1 " + FROM + " and mc.slug = ?)", Boolean.class, slug));
    }
}
