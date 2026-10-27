package com.harf29.commerce.marketing;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdminCampaignService {
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final Pattern COUPON = Pattern.compile("^[A-Z0-9_-]{3,64}$");

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;

    public AdminCampaignService(JdbcTemplate jdbc, StaffAuditRepository audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public List<CampaignRow> list() {
        return jdbc.query("""
            select mc.id, mc.name, mc.slug, mc.status, mc.banner_text,
                   mc.target_scope, mc.target_key, mc.starts_at, mc.ends_at,
                   pc.code as coupon_code, pc.discount_type, pc.discount_value,
                   pc.max_uses, pc.used_count, pc.is_active as coupon_active,
                   mc.created_at, mc.updated_at
            from marketing_campaigns mc
            left join pricing_coupons pc on pc.id = mc.coupon_id
            order by mc.updated_at desc, mc.id desc
            """,
            (rs, rowNum) -> new CampaignRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("slug"),
                rs.getString("status"),
                rs.getString("banner_text"),
                rs.getString("target_scope"),
                rs.getString("target_key"),
                rs.getObject("starts_at", OffsetDateTime.class),
                rs.getObject("ends_at", OffsetDateTime.class),
                rs.getString("coupon_code"),
                rs.getString("discount_type"),
                rs.getBigDecimal("discount_value"),
                (Integer) rs.getObject("max_uses"),
                rs.getInt("used_count"),
                rs.getObject("coupon_active") == null ? null : rs.getBoolean("coupon_active"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class)
            )
        );
    }

    @Transactional
    public CampaignRow create(long staffId, CampaignInput input) {
        CampaignInput value = validate(input);
        try {
            Long couponId = createCoupon(value);

            Long campaignId = jdbc.queryForObject("""
            insert into marketing_campaigns(
                name, slug, status, coupon_id, banner_text, target_scope, target_key,
                starts_at, ends_at, created_by_staff_id
            )
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            returning id
            """,
            Long.class,
            value.name(),
            value.slug(),
            value.status(),
            couponId,
            empty(value.bannerText()),
            value.targetScope(),
            "ALL".equals(value.targetScope()) ? null : value.targetKey(),
            value.startsAt(),
            value.endsAt(),
            staffId
        );
        if (campaignId == null) throw new IllegalStateException("Campaign id was not returned.");
        audit.record(
            staffId,
            "CAMPAIGN_CREATE",
            "MARKETING_CAMPAIGN",
            String.valueOf(campaignId),
            java.util.Map.of("slug", value.slug(), "status", value.status())
        );
            return find(campaignId);
        } catch (DuplicateKeyException duplicate) {
            throw conflict("Kampanya slug veya kupon kodu zaten kullanılıyor.");
        }
    }

    @Transactional
    public CampaignRow update(long staffId, long campaignId, CampaignInput input) {
        CampaignState state = state(campaignId);
        CampaignInput value = validate(input);

        try {
            Long couponId = state.couponId();
        if (value.couponCode() == null) {
            if (couponId != null) {
                jdbc.update("update pricing_coupons set is_active = false, updated_at = now() where id = ?", couponId);
            }
            couponId = null;
        } else if (couponId == null) {
            couponId = createCoupon(value);
        } else {
            jdbc.update("""
                update pricing_coupons
                set code = ?, discount_type = ?, discount_value = ?, starts_at = ?, ends_at = ?,
                    max_uses = ?, is_active = ?, updated_at = now()
                where id = ?
                """,
                value.couponCode(),
                value.discountType(),
                value.discountValue(),
                value.startsAt(),
                value.endsAt(),
                value.maxUses(),
                couponActive(value.status()),
                couponId
            );
        }

        jdbc.update("""
            update marketing_campaigns
            set name = ?, slug = ?, status = ?, coupon_id = ?, banner_text = ?,
                target_scope = ?, target_key = ?, starts_at = ?, ends_at = ?, updated_at = now()
            where id = ?
            """,
            value.name(),
            value.slug(),
            value.status(),
            couponId,
            empty(value.bannerText()),
            value.targetScope(),
            "ALL".equals(value.targetScope()) ? null : value.targetKey(),
            value.startsAt(),
            value.endsAt(),
            campaignId
        );
        audit.record(
            staffId,
            "CAMPAIGN_UPDATE",
            "MARKETING_CAMPAIGN",
            String.valueOf(campaignId),
            java.util.Map.of("status", value.status())
        );
            return find(campaignId);
        } catch (DuplicateKeyException duplicate) {
            throw conflict("Kampanya slug veya kupon kodu başka bir kayıtta kullanılıyor.");
        }
    }

    private Long createCoupon(CampaignInput value) {
        if (value.couponCode() == null) return null;
        return jdbc.queryForObject("""
            insert into pricing_coupons(
                code, discount_type, discount_value, starts_at, ends_at,
                max_uses, used_count, is_active, updated_at
            )
            values (?, ?, ?, ?, ?, ?, 0, ?, now())
            returning id
            """,
            Long.class,
            value.couponCode(),
            value.discountType(),
            value.discountValue(),
            value.startsAt(),
            value.endsAt(),
            value.maxUses(),
            couponActive(value.status())
        );
    }

    private CampaignInput validate(CampaignInput input) {
        if (input == null) throw bad("Kampanya zorunludur.");
        String name = required(input.name(), 180, "name");
        String slug = required(input.slug(), 180, "slug").toLowerCase(Locale.ROOT);
        if (!SLUG.matcher(slug).matches()) throw bad("Geçersiz kampanya slug.");
        String status = upper(input.status(), "status");
        if (!List.of("DRAFT", "ACTIVE", "PAUSED", "ENDED").contains(status)) {
            throw bad("Geçersiz kampanya durumu.");
        }
        String scope = upper(input.targetScope(), "targetScope");
        if (!List.of("ALL", "CATEGORY", "PRODUCT").contains(scope)) {
            throw bad("Geçersiz kampanya hedefi.");
        }
        String targetKey = empty(input.targetKey());
        if (!"ALL".equals(scope) && targetKey == null) throw bad("Hedef kategori/ürün anahtarı zorunludur.");
        validateTarget(scope, targetKey);

        if (input.startsAt() == null || input.endsAt() == null || !input.endsAt().isAfter(input.startsAt())) {
            throw bad("Kampanya tarih aralığı geçersiz.");
        }

        String couponCode = empty(input.couponCode());
        String discountType = empty(input.discountType());
        BigDecimal discountValue = input.discountValue();
        Integer maxUses = input.maxUses();

        if (couponCode != null) {
            couponCode = couponCode.toUpperCase(Locale.ROOT);
            if (!COUPON.matcher(couponCode).matches()) throw bad("Kupon kodu geçersiz.");
            discountType = upper(discountType, "discountType");
            if (!List.of("PERCENT", "FIXED").contains(discountType)) throw bad("İndirim tipi geçersiz.");
            if (discountValue == null || discountValue.signum() <= 0) throw bad("İndirim değeri sıfırdan büyük olmalı.");
            if ("PERCENT".equals(discountType) && discountValue.compareTo(new BigDecimal("100")) > 0) {
                throw bad("Yüzde indirim 100'ü aşamaz.");
            }
            if (maxUses != null && maxUses <= 0) throw bad("Kullanım limiti pozitif olmalı.");
        } else {
            discountType = null;
            discountValue = null;
            maxUses = null;
        }

        return new CampaignInput(
            name,
            slug,
            status,
            input.bannerText(),
            scope,
            targetKey,
            input.startsAt(),
            input.endsAt(),
            couponCode,
            discountType,
            discountValue,
            maxUses
        );
    }

    private void validateTarget(String scope, String targetKey) {
        if ("ALL".equals(scope)) return;

        Integer count;
        if ("CATEGORY".equals(scope)) {
            count = jdbc.queryForObject(
                "select count(*) from catalog_categories where slug = ? and is_active = true",
                Integer.class,
                targetKey
            );
            if (count == null || count == 0) {
                throw bad("Hedef kategori bulunamadı.");
            }
            return;
        }

        count = jdbc.queryForObject(
            "select count(*) from catalog_products where slug = ?",
            Integer.class,
            targetKey
        );
        if (count == null || count == 0) {
            throw bad("Hedef ürün bulunamadı.");
        }
    }

    private CampaignRow find(long id) {
        return list().stream().filter(row -> row.id() == id).findFirst().orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kampanya bulunamadı.")
        );
    }

    private CampaignState state(long id) {
        return jdbc.query("""
            select id, coupon_id
            from marketing_campaigns
            where id = ?
            for update
            """,
            (rs, rowNum) -> new CampaignState(rs.getLong("id"), (Long) rs.getObject("coupon_id")),
            id
        ).stream().findFirst().orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kampanya bulunamadı.")
        );
    }

    private static boolean couponActive(String status) {
        return "ACTIVE".equals(status);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static String required(String value, int max, String field) {
        String normalized = empty(value);
        if (normalized == null || normalized.length() > max) throw bad("Geçersiz " + field + ".");
        return normalized;
    }

    private static String upper(String value, String field) {
        String normalized = empty(value);
        if (normalized == null) throw bad(field + " zorunludur.");
        return normalized.toUpperCase(Locale.ROOT);
    }

    private static String empty(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record CampaignInput(
        String name,
        String slug,
        String status,
        String bannerText,
        String targetScope,
        String targetKey,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        String couponCode,
        String discountType,
        BigDecimal discountValue,
        Integer maxUses
    ) {}

    public record CampaignRow(
        long id,
        String name,
        String slug,
        String status,
        String bannerText,
        String targetScope,
        String targetKey,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        String couponCode,
        String discountType,
        BigDecimal discountValue,
        Integer maxUses,
        int usedCount,
        Boolean couponActive,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}

    private record CampaignState(long id, Long couponId) {}
}
