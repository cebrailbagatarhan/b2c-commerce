package com.harf29.commerce.marketing;

import com.harf29.commerce.catalog.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/marketing/collections")
public class CollectionController {
    private final JdbcTemplate jdbc;
    private final PublicCatalogRepository catalog;
    public CollectionController(JdbcTemplate jdbc, PublicCatalogRepository catalog) { this.jdbc = jdbc; this.catalog = catalog; }

    private static final String FROM = """
        from marketing_campaigns mc left join pricing_coupons pc on pc.id = mc.coupon_id
        where mc.status = 'ACTIVE' and mc.ends_at > now()
          and mc.starts_at <= now() + interval '7 days'
          and (mc.coupon_id is null or (pc.is_active and pc.ends_at > now()
               and (pc.max_uses is null or pc.used_count < pc.max_uses)))
        """;
    private static final String SELECT = """
        select mc.slug, mc.name, mc.banner_text, mc.target_scope, mc.target_key, mc.starts_at, mc.ends_at,
               case when mc.starts_at > now() then 'UPCOMING' else 'CURRENT' end as phase,
               case when mc.starts_at <= now() and pc.starts_at <= now() then pc.code end as coupon_code,
               pc.discount_type, pc.discount_value
        """;
    private static final RowMapper<Collection> MAPPER = (rs, row) -> new Collection(rs.getString("slug"), rs.getString("name"),
        rs.getString("banner_text"), rs.getString("target_scope"), rs.getString("target_key"),
        rs.getObject("starts_at", OffsetDateTime.class), rs.getObject("ends_at", OffsetDateTime.class),
        rs.getString("phase"), rs.getString("coupon_code"), rs.getString("discount_type"), rs.getBigDecimal("discount_value"));

    @GetMapping
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ResponseEntity<CollectionPage> list(@RequestParam(defaultValue = "CURRENT") String phase,
        @RequestParam(defaultValue = "0") int page) {
        if (!List.of("CURRENT", "UPCOMING").contains(phase)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        validatePage(page);
        String where = FROM + ("CURRENT".equals(phase) ? " and mc.starts_at <= now() " : " and mc.starts_at > now() ");
        Long total = jdbc.queryForObject("select count(*) " + where, Long.class);
        List<Collection> items = jdbc.query(SELECT + where + " order by mc.starts_at, mc.id limit 24 offset ?", MAPPER, (long)page * 24);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CollectionPage(items, page, total == null ? 0 : total));
    }

    @GetMapping("/{slug}")
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ResponseEntity<CollectionDetail> detail(@PathVariable String slug, @RequestParam(defaultValue = "0") int page) {
        validatePage(page);
        if (slug.length() > 180) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Collection collection = jdbc.query(SELECT + FROM + " and mc.slug = ?", MAPPER, slug).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        PublicCatalogPage products = catalog.campaignProducts(collection.targetScope(), collection.targetKey(), page, 24);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CollectionDetail(collection, products));
    }

    private static void validatePage(int page) {
        if (page < 0 || page > 1000000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }
    public record Collection(String slug, String name, String bannerText, String targetScope, String targetKey,
        OffsetDateTime startsAt, OffsetDateTime endsAt, String phase, String couponCode, String discountType, BigDecimal discountValue) {}
    public record CollectionPage(List<Collection> items, int page, long totalItems) {}
    public record CollectionDetail(Collection collection, PublicCatalogPage products) {}
}
