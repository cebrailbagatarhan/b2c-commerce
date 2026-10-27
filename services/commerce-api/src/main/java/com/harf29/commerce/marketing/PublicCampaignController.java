package com.harf29.commerce.marketing;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/marketing/campaigns")
public class PublicCampaignController {
    private final JdbcTemplate jdbc;

    public PublicCampaignController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/active")
    public List<PublicCampaign> active(
        @RequestParam(required = false) String category,
        @RequestParam(required = false) String product
    ) {
        String categoryKey = normalize(category);
        String productKey = normalize(product);

        return jdbc.query("""
            select mc.slug,
                   mc.name,
                   mc.banner_text,
                   mc.target_scope,
                   mc.target_key,
                   mc.starts_at,
                   mc.ends_at,
                   pc.code as coupon_code,
                   pc.discount_type,
                   pc.discount_value
            from marketing_campaigns mc
            left join pricing_coupons pc on pc.id = mc.coupon_id
            where mc.status = 'ACTIVE'
              and mc.starts_at <= now()
              and mc.ends_at > now()
              and (
                mc.target_scope = 'ALL'
                or (mc.target_scope = 'CATEGORY' and mc.target_key = ?)
                or (mc.target_scope = 'PRODUCT' and mc.target_key = ?)
              )
            order by
              case mc.target_scope when 'PRODUCT' then 0 when 'CATEGORY' then 1 else 2 end,
              mc.ends_at,
              mc.id
            limit 6
            """,
            (rs, rowNum) -> new PublicCampaign(
                rs.getString("slug"),
                rs.getString("name"),
                rs.getString("banner_text"),
                rs.getString("target_scope"),
                rs.getString("target_key"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                rs.getString("coupon_code"),
                rs.getString("discount_type"),
                rs.getBigDecimal("discount_value")
            ),
            categoryKey,
            productKey
        );
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? "" : value.trim();
    }

    public record PublicCampaign(
        String slug,
        String name,
        String bannerText,
        String targetScope,
        String targetKey,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        String couponCode,
        String discountType,
        BigDecimal discountValue
    ) {}
}
