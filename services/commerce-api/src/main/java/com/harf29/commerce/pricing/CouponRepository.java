package com.harf29.commerce.pricing;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class CouponRepository {
    private final JdbcTemplate jdbc;

    public CouponRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Coupon> findEligible(String rawCode) {
        String code = normalize(rawCode);
        if (code == null) return Optional.empty();

        List<Coupon> rows = jdbc.query("""
            select c.id, c.code, c.discount_type, c.discount_value,
                   c.starts_at, c.ends_at, c.max_uses, c.used_count,
                   coalesce(mc.target_scope, 'ALL') as target_scope,
                   mc.target_key,
                   mc.slug as campaign_slug
            from pricing_coupons c
            left join marketing_campaigns mc on mc.coupon_id = c.id
            where c.code = ?
              and c.is_active = true
              and c.starts_at <= now()
              and c.ends_at > now()
              and (c.max_uses is null or c.used_count < c.max_uses)
              and (
                mc.id is null
                or (
                  mc.status = 'ACTIVE'
                  and mc.starts_at <= now()
                  and mc.ends_at > now()
                )
              )
            """,
            (rs, rowNum) -> map(rs, rowNum),
            code
        );
        return rows.stream().findFirst();
    }

    @Transactional
    public Coupon consume(String rawCode, String redemptionKey) {
        String code = normalize(rawCode);
        if (code == null || redemptionKey == null || redemptionKey.isBlank()) {
            throw new PricingException("Kupon kodu ve kullanım anahtarı zorunludur.");
        }

        Optional<String> existing = redemptionCouponCode(redemptionKey);
        if (existing.isPresent()) {
            if (!existing.get().equals(code)) {
                throw new PricingException("Bu kullanım anahtarı başka bir kuponla işlendi.");
            }
            return findByCode(code).orElseThrow(() -> new PricingException("Kupon bulunamadı."));
        }

        Optional<Coupon> locked = lockEligible(code);
        if (locked.isEmpty()) {
            Optional<String> afterWait = redemptionCouponCode(redemptionKey);
            if (afterWait.isPresent() && afterWait.get().equals(code)) {
                return findByCode(code).orElseThrow(() -> new PricingException("Kupon bulunamadı."));
            }
            throw new PricingException("Kupon geçersiz, kampanya aktif değil, süresi dolmuş veya kullanım limiti dolmuş.");
        }
        Coupon coupon = locked.get();

        int inserted = jdbc.update("""
                insert into pricing_coupon_redemptions(coupon_id, redemption_key)
                values (?, ?)
                on conflict (redemption_key) do nothing
                """, coupon.id(), redemptionKey);
        if (inserted == 0) {
            // A contender may have committed while we waited for the coupon lock.
            // ON CONFLICT keeps this PostgreSQL transaction usable.
            String redeemedCode = redemptionCouponCode(redemptionKey).orElseThrow();
            if (!redeemedCode.equals(code)) {
                throw new PricingException("Bu kullanım anahtarı başka bir kuponla işlendi.");
            }
            return findByCode(code).orElseThrow(() -> new PricingException("Kupon bulunamadı."));
        }

        int changed = jdbc.update("""
            update pricing_coupons
            set used_count = used_count + 1, updated_at = now()
            where id = ?
              and (max_uses is null or used_count < max_uses)
            """, coupon.id());
        if (changed != 1) {
            throw new PricingException("Kupon kullanım limiti dolmuş.");
        }
        return new Coupon(
            coupon.id(),
            coupon.code(),
            coupon.discountType(),
            coupon.discountValue(),
            coupon.startsAt(),
            coupon.endsAt(),
            coupon.maxUses(),
            coupon.usedCount() + 1,
            coupon.targetScope(),
            coupon.targetKey(),
            coupon.campaignSlug()
        );
    }

    /**
     * Releases a previously consumed coupon use exactly once. Safe to call repeatedly
     * (cancel/expire races, retries): only the call that flips released_at decrements.
     */
    @Transactional
    public boolean release(String redemptionKey) {
        if (redemptionKey == null || redemptionKey.isBlank()) return false;
        List<Long> couponIds = jdbc.query("""
            update pricing_coupon_redemptions
            set released_at = now()
            where redemption_key = ? and released_at is null
            returning coupon_id
            """, (rs, rowNum) -> rs.getLong(1), redemptionKey);
        if (couponIds.isEmpty()) return false;
        jdbc.update("""
            update pricing_coupons
            set used_count = greatest(used_count - 1, 0), updated_at = now()
            where id = ?
            """, couponIds.get(0));
        return true;
    }

    private Optional<String> redemptionCouponCode(String redemptionKey) {
        List<String> rows = jdbc.query("""
            select c.code
            from pricing_coupon_redemptions r
            join pricing_coupons c on c.id = r.coupon_id
            where r.redemption_key = ?
            """, (rs, rowNum) -> rs.getString(1), redemptionKey);
        return rows.stream().findFirst();
    }

    private Optional<Coupon> lockEligible(String code) {
        List<Coupon> rows = jdbc.query("""
            select c.id, c.code, c.discount_type, c.discount_value,
                   c.starts_at, c.ends_at, c.max_uses, c.used_count,
                   coalesce(mc.target_scope, 'ALL') as target_scope,
                   mc.target_key,
                   mc.slug as campaign_slug
            from pricing_coupons c
            left join marketing_campaigns mc on mc.coupon_id = c.id
            where c.code = ?
              and c.is_active = true
              and c.starts_at <= now()
              and c.ends_at > now()
              and (c.max_uses is null or c.used_count < c.max_uses)
              and (
                mc.id is null
                or (
                  mc.status = 'ACTIVE'
                  and mc.starts_at <= now()
                  and mc.ends_at > now()
                )
              )
            for update of c
            """,
            (rs, rowNum) -> map(rs, rowNum),
            code
        );
        return rows.stream().findFirst();
    }

    private Optional<Coupon> findByCode(String code) {
        List<Coupon> rows = jdbc.query("""
            select c.id, c.code, c.discount_type, c.discount_value,
                   c.starts_at, c.ends_at, c.max_uses, c.used_count,
                   coalesce(mc.target_scope, 'ALL') as target_scope,
                   mc.target_key,
                   mc.slug as campaign_slug
            from pricing_coupons c
            left join marketing_campaigns mc on mc.coupon_id = c.id
            where c.code = ?
            """,
            (rs, rowNum) -> map(rs, rowNum),
            code
        );
        return rows.stream().findFirst();
    }

    private Coupon map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new Coupon(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("discount_type"),
            rs.getBigDecimal("discount_value"),
            rs.getObject("starts_at", OffsetDateTime.class),
            rs.getObject("ends_at", OffsetDateTime.class),
            (Integer) rs.getObject("max_uses"),
            rs.getInt("used_count"),
            rs.getString("target_scope"),
            rs.getString("target_key"),
            rs.getString("campaign_slug")
        );
    }

    static String normalize(String rawCode) {
        if (rawCode == null) return null;
        String normalized = rawCode.trim().toUpperCase(java.util.Locale.ROOT);
        return normalized.isBlank() ? null : normalized;
    }

    public record Coupon(
        long id,
        String code,
        String discountType,
        BigDecimal discountValue,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        Integer maxUses,
        int usedCount,
        String targetScope,
        String targetKey,
        String campaignSlug
    ) {}
}
