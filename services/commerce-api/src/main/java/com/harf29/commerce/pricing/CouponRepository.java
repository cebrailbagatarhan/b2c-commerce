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
            select id, code, discount_type, discount_value, starts_at, ends_at, max_uses, used_count
            from pricing_coupons
            where code = ?
              and is_active = true
              and starts_at <= now()
              and ends_at > now()
              and (max_uses is null or used_count < max_uses)
            """,
            (rs, rowNum) -> new Coupon(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("discount_type"),
                rs.getBigDecimal("discount_value"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                (Integer) rs.getObject("max_uses"),
                rs.getInt("used_count")
            ),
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
            throw new PricingException("Kupon geçersiz, süresi dolmuş veya kullanım limiti dolmuş.");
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
            coupon.id(), coupon.code(), coupon.discountType(), coupon.discountValue(),
            coupon.startsAt(), coupon.endsAt(), coupon.maxUses(), coupon.usedCount() + 1
        );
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
            select id, code, discount_type, discount_value, starts_at, ends_at, max_uses, used_count
            from pricing_coupons
            where code = ?
              and is_active = true
              and starts_at <= now()
              and ends_at > now()
              and (max_uses is null or used_count < max_uses)
            for update
            """, (rs, rowNum) -> new Coupon(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("discount_type"),
                rs.getBigDecimal("discount_value"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                (Integer) rs.getObject("max_uses"),
                rs.getInt("used_count")
            ), code);
        return rows.stream().findFirst();
    }

    private Optional<Coupon> findByCode(String code) {
        List<Coupon> rows = jdbc.query("""
            select id, code, discount_type, discount_value, starts_at, ends_at, max_uses, used_count
            from pricing_coupons where code = ?
            """, (rs, rowNum) -> new Coupon(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("discount_type"),
                rs.getBigDecimal("discount_value"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                (Integer) rs.getObject("max_uses"),
                rs.getInt("used_count")
            ), code);
        return rows.stream().findFirst();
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
        int usedCount
    ) {}
}
