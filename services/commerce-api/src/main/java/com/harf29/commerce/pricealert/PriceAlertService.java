package com.harf29.commerce.pricealert;

import com.harf29.commerce.account.AccountRateLimitService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer facing price-drop subscriptions. The "current public price" is catalog_skus.public_price, the
 * same value the storefront shows; prices are never taken from the client. Only logged-in, e-mail-verified
 * customers can reach this. Campaign/coupon discounts are cart-level and are not part of the public price.
 */
@Service
public class PriceAlertService {
    static final String RATE_SCOPE = "price-alert";

    private final JdbcTemplate jdbc;
    private final PriceAlertProperties properties;
    private final AccountRateLimitService rateLimits;

    public PriceAlertService(JdbcTemplate jdbc, PriceAlertProperties properties, AccountRateLimitService rateLimits) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.rateLimits = rateLimits;
    }

    @Transactional(readOnly = true)
    public List<PriceAlertView> list(long accountId) {
        return jdbc.query("""
            select s.sku_code, s.variant_key, p.name, p.slug, s.public_price,
                   sub.price_at_subscription, sub.target_price, sub.created_at
            from price_alert_subscriptions sub
            join catalog_skus s on s.id = sub.sku_id
            join catalog_products p on p.id = s.product_id
            where sub.account_id = ? and sub.status = 'ACTIVE'
            order by sub.created_at desc, sub.id desc
            """,
            (rs, rowNum) -> new PriceAlertView(
                rs.getString("sku_code"),
                rs.getString("variant_key"),
                rs.getString("name"),
                rs.getString("slug"),
                rs.getBigDecimal("public_price"),
                rs.getBigDecimal("price_at_subscription"),
                rs.getBigDecimal("target_price"),
                rs.getObject("created_at", OffsetDateTime.class)
            ),
            accountId
        );
    }

    @Transactional
    public PriceAlertView subscribe(long accountId, String skuCode, BigDecimal targetPrice) {
        rateLimits.consume(RATE_SCOPE, String.valueOf(accountId), properties.getMaxRequestsPerWindow());

        BigDecimal target = normalizeTarget(targetPrice);

        // Serialise per account so concurrent requests cannot exceed the cap.
        jdbc.query("select id from customer_accounts where id = ? for update",
            (rs, rowNum) -> rs.getLong(1), accountId);

        // FOR SHARE blocks a concurrent price update until we commit, so a drop cannot slip between the
        // price check and the insert without seeing this subscription.
        SkuRow sku = jdbc.query("""
            select s.id, s.sku_code, s.variant_key, s.is_active as sku_active, s.public_price,
                   p.name, p.slug, p.is_active as product_active, p.publication_status,
                   (p.published_at is not null and p.published_at <= now()) as visible
            from catalog_skus s
            join catalog_products p on p.id = s.product_id
            where s.sku_code = ?
            for share of s
            """,
            (rs, rowNum) -> new SkuRow(
                rs.getLong("id"),
                rs.getString("sku_code"),
                rs.getString("variant_key"),
                rs.getBoolean("sku_active"),
                rs.getBigDecimal("public_price"),
                rs.getString("name"),
                rs.getString("slug"),
                rs.getBoolean("product_active"),
                rs.getString("publication_status"),
                rs.getBoolean("visible")
            ),
            skuCode == null ? "" : skuCode.trim()
        ).stream().findFirst().orElseThrow(PriceAlertService::notFound);

        if (!sku.productActive() || !"PUBLISHED".equals(sku.publicationStatus()) || !sku.visible()
            || !sku.skuActive() || sku.price() == null) {
            throw notFound();
        }
        if (target != null && target.compareTo(sku.price()) >= 0) {
            throw new PriceAlertException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Hedef fiyat güncel fiyattan düşük olmalı.");
        }

        List<Existing> existing = jdbc.query("""
            select id, target_price, price_at_subscription, created_at
            from price_alert_subscriptions
            where account_id = ? and sku_id = ? and status = 'ACTIVE'
            """,
            (rs, rowNum) -> new Existing(
                rs.getLong("id"),
                rs.getBigDecimal("target_price"),
                rs.getBigDecimal("price_at_subscription"),
                rs.getObject("created_at", OffsetDateTime.class)),
            accountId, sku.id());
        if (!existing.isEmpty()) {
            Existing current = existing.getFirst();
            if (sameTarget(current.target(), target)) {
                return view(sku, current.priceAtSubscription(), current.target(), current.createdAt());
            }
            // A changed target re-baselines the "any drop" reference to the price the customer sees now.
            jdbc.update("""
                update price_alert_subscriptions
                set target_price = ?, price_at_subscription = ?, updated_at = now()
                where id = ? and status = 'ACTIVE'
                """, target, sku.price(), current.id());
            return view(sku, sku.price(), target, current.createdAt());
        }

        Integer active = jdbc.queryForObject("""
            select count(*) from price_alert_subscriptions
            where account_id = ? and status = 'ACTIVE'
            """, Integer.class, accountId);
        if (active != null && active >= Math.max(1, properties.getMaxActivePerAccount())) {
            throw new PriceAlertException(HttpStatus.CONFLICT,
                "En fazla " + properties.getMaxActivePerAccount()
                    + " ürün için fiyat alarmı kurabilirsin. Önce birini iptal et.");
        }

        OffsetDateTime createdAt = jdbc.queryForObject("""
            insert into price_alert_subscriptions(account_id, sku_id, target_price, price_at_subscription)
            values (?, ?, ?, ?)
            returning created_at
            """, OffsetDateTime.class, accountId, sku.id(), target, sku.price());
        return view(sku, sku.price(), target, createdAt);
    }

    /** Idempotent: cancelling something that is not active (or not yours) is a no-op. */
    @Transactional
    public void cancel(long accountId, String skuCode) {
        rateLimits.consume(RATE_SCOPE, String.valueOf(accountId), properties.getMaxRequestsPerWindow());
        jdbc.update("""
            update price_alert_subscriptions sub
            set status = 'CANCELLED', cancelled_at = now(), updated_at = now()
            from catalog_skus s
            where sub.sku_id = s.id
              and s.sku_code = ?
              and sub.account_id = ?
              and sub.status = 'ACTIVE'
            """, skuCode == null ? "" : skuCode.trim(), accountId);
    }

    static BigDecimal normalizeTarget(BigDecimal value) {
        if (value == null) return null;
        BigDecimal stripped = value.stripTrailingZeros();
        if (value.signum() <= 0 || stripped.scale() > 2 || stripped.precision() - stripped.scale() > 12) {
            throw new PriceAlertException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Hedef fiyat geçerli bir tutar olmalı (en fazla iki ondalık).");
        }
        return value.setScale(2);
    }

    private static boolean sameTarget(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) return a == null && b == null;
        return a.compareTo(b) == 0;
    }

    private static PriceAlertException notFound() {
        return new PriceAlertException(HttpStatus.NOT_FOUND, "Ürün bulunamadı.");
    }

    private static PriceAlertView view(SkuRow sku, BigDecimal baseline, BigDecimal target, OffsetDateTime createdAt) {
        return new PriceAlertView(sku.skuCode(), sku.variantKey(), sku.productName(), sku.slug(),
            sku.price(), baseline, target, createdAt);
    }

    public record PriceAlertView(
        String skuCode,
        String variantKey,
        String productName,
        String productSlug,
        BigDecimal currentPrice,
        BigDecimal priceAtSubscription,
        BigDecimal targetPrice,
        OffsetDateTime createdAt
    ) {}

    private record Existing(long id, BigDecimal target, BigDecimal priceAtSubscription, OffsetDateTime createdAt) {}

    private record SkuRow(
        long id,
        String skuCode,
        String variantKey,
        boolean skuActive,
        BigDecimal price,
        String productName,
        String slug,
        boolean productActive,
        String publicationStatus,
        boolean visible
    ) {}
}
