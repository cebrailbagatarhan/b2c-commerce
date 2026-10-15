package com.harf29.commerce.marketing;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Admin-managed automatic promotions (N23). Every create/update appends a full snapshot to
 * pricing_promotion_versions and an audit event; updates are optimistic (the caller sends the
 * version it edited) so two staff members never silently overwrite each other.
 */
@Service
public class AdminPromotionService {
    static final Set<String> TYPES = Set.of("PERCENT_OFF", "THRESHOLD_FIXED", "BUY_X_PAY_Y");
    static final Set<String> SCOPES = Set.of("ALL", "CATEGORY", "BRAND", "PRODUCT");
    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final BigDecimal MAX_MONEY = new BigDecimal("10000000");
    private static final int MAX_TARGETS = 50;

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;

    public AdminPromotionService(JdbcTemplate jdbc, StaffAuditRepository audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
    }

    public List<PromotionRow> list() {
        List<PromotionRow> rows = jdbc.query(SELECT + " order by p.priority, p.id", (rs, n) -> map(rs));
        return rows.stream().map(this::withTargets).toList();
    }

    public PromotionDetail get(long id) {
        PromotionRow row = withTargets(find(id));
        List<VersionRow> versions = jdbc.query("""
            select v.version, v.changed_at, v.changed_by_staff_id, s.email, v.snapshot::text as snapshot
            from pricing_promotion_versions v
            left join staff_accounts s on s.id = v.changed_by_staff_id
            where v.promotion_id = ?
            order by v.version desc
            """, (rs, n) -> new VersionRow(
                rs.getInt("version"),
                rs.getObject("changed_at", OffsetDateTime.class),
                (Long) rs.getObject("changed_by_staff_id"),
                rs.getString("email"),
                json.readTree(rs.getString("snapshot"))
            ), id);
        return new PromotionDetail(row, versions);
    }

    @Transactional
    public PromotionDetail create(long staffId, PromotionInput input) {
        Valid value = validate(input);
        Long id = jdbc.queryForObject("""
            insert into pricing_promotions(
                name, promo_type, target_scope, percent_off, fixed_off, threshold_gross,
                buy_quantity, pay_quantity, max_discount, starts_at, ends_at, is_active,
                priority, stackable_with_coupon, created_by_staff_id, updated_by_staff_id
            )
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            returning id
            """, Long.class,
            value.name(), value.type(), value.scope(), value.percentOff(), value.fixedOff(),
            value.thresholdGross(), value.buyQuantity(), value.payQuantity(), value.maxDiscount(),
            value.startsAt(), value.endsAt(), value.active(), value.priority(), value.stackable(),
            staffId, staffId);
        if (id == null) throw new IllegalStateException("Promotion id was not returned.");
        writeTargets(id, value.targets());
        snapshot(id, 1, staffId);
        audit.record(staffId, "PROMOTION_CREATE", "PRICING_PROMOTION", String.valueOf(id), summary(value, 1, null));
        return get(id);
    }

    @Transactional
    public PromotionDetail update(long staffId, long id, PromotionInput input) {
        PromotionRow current = withTargets(lock(id));
        if (input == null || input.version() == null) throw bad("Kampanya sürümü zorunludur.");
        if (input.version() != current.version()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Kampanya başka biri tarafından değiştirildi. Sayfayı yenileyin.");
        }
        Valid value = validate(input);
        int nextVersion = current.version() + 1;
        jdbc.update("""
            update pricing_promotions
            set name = ?, promo_type = ?, target_scope = ?, percent_off = ?, fixed_off = ?,
                threshold_gross = ?, buy_quantity = ?, pay_quantity = ?, max_discount = ?,
                starts_at = ?, ends_at = ?, is_active = ?, priority = ?, stackable_with_coupon = ?,
                version = ?, updated_by_staff_id = ?, updated_at = now()
            where id = ?
            """,
            value.name(), value.type(), value.scope(), value.percentOff(), value.fixedOff(),
            value.thresholdGross(), value.buyQuantity(), value.payQuantity(), value.maxDiscount(),
            value.startsAt(), value.endsAt(), value.active(), value.priority(), value.stackable(),
            nextVersion, staffId, id);
        jdbc.update("delete from pricing_promotion_targets where promotion_id = ?", id);
        writeTargets(id, value.targets());
        snapshot(id, nextVersion, staffId);
        audit.record(staffId, "PROMOTION_UPDATE", "PRICING_PROMOTION", String.valueOf(id),
            summary(value, nextVersion, current));
        return get(id);
    }

    // ---- validation -----------------------------------------------------------------------

    private Valid validate(PromotionInput input) {
        if (input == null) throw bad("Kampanya zorunludur.");
        String name = input.name() == null ? "" : input.name().trim();
        if (name.isEmpty() || name.length() > 120) throw bad("Kampanya adı 1-120 karakter olmalıdır.");
        String type = input.type() == null ? "" : input.type().trim().toUpperCase(java.util.Locale.ROOT);
        if (!TYPES.contains(type)) throw bad("Geçersiz kampanya tipi.");
        String scope = input.targetScope() == null ? "ALL" : input.targetScope().trim().toUpperCase(java.util.Locale.ROOT);
        if (!SCOPES.contains(scope)) throw bad("Geçersiz hedef türü.");
        if (!"THRESHOLD_FIXED".equals(type) && "ALL".equals(scope)) {
            throw bad("Bu kampanya tipi için kategori, marka veya ürün seçilmelidir.");
        }
        Set<String> targets = new LinkedHashSet<>();
        if (!"ALL".equals(scope)) {
            if (input.targetKeys() == null || input.targetKeys().isEmpty()) throw bad("En az bir hedef seçilmelidir.");
            for (String key : input.targetKeys()) {
                String slug = key == null ? "" : key.trim().toLowerCase(java.util.Locale.ROOT);
                if (!SLUG.matcher(slug).matches() || slug.length() > 180) throw bad("Geçersiz hedef anahtarı.");
                targets.add(slug);
            }
            if (targets.size() > MAX_TARGETS) throw bad("En fazla " + MAX_TARGETS + " hedef seçilebilir.");
            requireTargetsExist(scope, targets);
        }
        if (input.startsAt() == null || input.endsAt() == null || !input.endsAt().isAfter(input.startsAt())) {
            throw bad("Bitiş zamanı başlangıçtan sonra olmalıdır.");
        }
        int priority = input.priority() == null ? 100 : input.priority();
        if (priority < 0 || priority > 10000) throw bad("Öncelik 0 ile 10000 arasında olmalıdır.");
        BigDecimal maxDiscount = input.maxDiscount() == null ? null : money(input.maxDiscount(), "Sipariş başına üst sınır");

        BigDecimal percent = null, fixed = null, threshold = null;
        Integer buy = null, pay = null;
        switch (type) {
            case "PERCENT_OFF" -> {
                if (input.percentOff() == null || input.percentOff().signum() <= 0
                    || input.percentOff().compareTo(new BigDecimal("100")) > 0 || input.percentOff().scale() > 2) {
                    throw bad("Yüzde indirim 0'dan büyük, en fazla 100 ve en çok 2 ondalıklı olmalıdır.");
                }
                percent = input.percentOff().setScale(2);
            }
            case "THRESHOLD_FIXED" -> {
                fixed = money(input.fixedOff(), "İndirim tutarı");
                threshold = money(input.thresholdGross(), "Sepet eşiği");
            }
            default -> {
                buy = input.buyQuantity();
                pay = input.payQuantity();
                if (buy == null || pay == null || buy < 2 || buy > 20 || pay < 1 || pay >= buy) {
                    throw bad("X al Y öde için 2 ≤ X ≤ 20 ve 1 ≤ Y < X olmalıdır.");
                }
            }
        }
        return new Valid(name, type, scope, List.copyOf(targets), percent, fixed, threshold, buy, pay,
            maxDiscount, input.startsAt(), input.endsAt(), input.active() == null || input.active(),
            priority, Boolean.TRUE.equals(input.stackableWithCoupon()));
    }

    private BigDecimal money(BigDecimal value, String label) {
        if (value == null || value.signum() <= 0 || value.scale() > 2 || value.compareTo(MAX_MONEY) > 0) {
            throw bad(label + " 0'dan büyük, en çok 2 ondalıklı ve 10.000.000 TL'yi aşmayan bir tutar olmalıdır.");
        }
        return value.setScale(2);
    }

    private void requireTargetsExist(String scope, Set<String> keys) {
        String table = switch (scope) {
            case "CATEGORY" -> "catalog_categories";
            case "BRAND" -> "catalog_brands";
            default -> "catalog_products";
        };
        Integer found = jdbc.queryForObject(
            "select count(*) from " + table + " where slug = any (?::text[])",
            Integer.class, (Object) keys.toArray(String[]::new));
        if (found == null || found != keys.size()) throw bad("Seçilen hedeflerden biri bulunamadı.");
    }

    // ---- persistence ----------------------------------------------------------------------

    private static final String SELECT = """
        select p.id, p.name, p.promo_type, p.target_scope, p.percent_off, p.fixed_off, p.threshold_gross,
               p.buy_quantity, p.pay_quantity, p.max_discount, p.starts_at, p.ends_at, p.is_active,
               p.priority, p.stackable_with_coupon, p.version, p.created_at, p.updated_at
        from pricing_promotions p
        """;

    private PromotionRow find(long id) {
        return jdbc.query(SELECT + " where p.id = ?", (rs, n) -> map(rs), id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kampanya bulunamadı."));
    }

    private PromotionRow lock(long id) {
        return jdbc.query(SELECT + " where p.id = ? for update of p", (rs, n) -> map(rs), id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Kampanya bulunamadı."));
    }

    private PromotionRow map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new PromotionRow(
            rs.getLong("id"), rs.getString("name"), rs.getString("promo_type"), rs.getString("target_scope"),
            List.of(), rs.getBigDecimal("percent_off"), rs.getBigDecimal("fixed_off"),
            rs.getBigDecimal("threshold_gross"), (Integer) rs.getObject("buy_quantity"),
            (Integer) rs.getObject("pay_quantity"), rs.getBigDecimal("max_discount"),
            rs.getObject("starts_at", OffsetDateTime.class), rs.getObject("ends_at", OffsetDateTime.class),
            rs.getBoolean("is_active"), rs.getInt("priority"), rs.getBoolean("stackable_with_coupon"),
            rs.getInt("version"), rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class));
    }

    private PromotionRow withTargets(PromotionRow row) {
        List<String> keys = jdbc.queryForList(
            "select target_key from pricing_promotion_targets where promotion_id = ? order by target_key",
            String.class, row.id());
        return new PromotionRow(row.id(), row.name(), row.type(), row.targetScope(), keys, row.percentOff(),
            row.fixedOff(), row.thresholdGross(), row.buyQuantity(), row.payQuantity(), row.maxDiscount(),
            row.startsAt(), row.endsAt(), row.active(), row.priority(), row.stackableWithCoupon(),
            row.version(), row.createdAt(), row.updatedAt());
    }

    private void writeTargets(long id, List<String> keys) {
        for (String key : keys) {
            jdbc.update("insert into pricing_promotion_targets(promotion_id, target_key) values (?, ?)", id, key);
        }
    }

    private void snapshot(long id, int version, long staffId) {
        PromotionRow row = withTargets(find(id));
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("name", row.name());
        state.put("type", row.type());
        state.put("targetScope", row.targetScope());
        state.put("targetKeys", row.targetKeys());
        state.put("percentOff", row.percentOff());
        state.put("fixedOff", row.fixedOff());
        state.put("thresholdGross", row.thresholdGross());
        state.put("buyQuantity", row.buyQuantity());
        state.put("payQuantity", row.payQuantity());
        state.put("maxDiscount", row.maxDiscount());
        state.put("startsAt", row.startsAt() == null ? null : row.startsAt().toString());
        state.put("endsAt", row.endsAt() == null ? null : row.endsAt().toString());
        state.put("active", row.active());
        state.put("priority", row.priority());
        state.put("stackableWithCoupon", row.stackableWithCoupon());
        jdbc.update("""
            insert into pricing_promotion_versions(promotion_id, version, snapshot, changed_by_staff_id)
            values (?, ?, ?::jsonb, ?)
            """, id, version, json.writeValueAsString(state), staffId);
    }

    private Map<String, Object> summary(Valid value, int version, PromotionRow previous) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("name", value.name());
        meta.put("type", value.type());
        meta.put("version", version);
        meta.put("active", value.active());
        if (previous != null) {
            List<String> changed = new ArrayList<>();
            if (!previous.name().equals(value.name())) changed.add("name");
            if (previous.active() != value.active()) changed.add("active");
            if (previous.priority() != value.priority()) changed.add("priority");
            if (previous.stackableWithCoupon() != value.stackable()) changed.add("stackableWithCoupon");
            if (!previous.targetKeys().equals(value.targets().stream().sorted().toList())) changed.add("targets");
            if (!previous.startsAt().isEqual(value.startsAt()) || !previous.endsAt().isEqual(value.endsAt())) changed.add("window");
            if (!java.util.Objects.equals(previous.type(), value.type())) changed.add("type");
            meta.put("changed", changed);
        }
        return meta;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private record Valid(
        String name, String type, String scope, List<String> targets, BigDecimal percentOff,
        BigDecimal fixedOff, BigDecimal thresholdGross, Integer buyQuantity, Integer payQuantity,
        BigDecimal maxDiscount, OffsetDateTime startsAt, OffsetDateTime endsAt, boolean active,
        int priority, boolean stackable
    ) {}

    public record PromotionInput(
        String name, String type, String targetScope, List<String> targetKeys, BigDecimal percentOff,
        BigDecimal fixedOff, BigDecimal thresholdGross, Integer buyQuantity, Integer payQuantity,
        BigDecimal maxDiscount, OffsetDateTime startsAt, OffsetDateTime endsAt, Boolean active,
        Integer priority, Boolean stackableWithCoupon, Integer version
    ) {}

    public record PromotionRow(
        long id, String name, String type, String targetScope, List<String> targetKeys, BigDecimal percentOff,
        BigDecimal fixedOff, BigDecimal thresholdGross, Integer buyQuantity, Integer payQuantity,
        BigDecimal maxDiscount, OffsetDateTime startsAt, OffsetDateTime endsAt, boolean active, int priority,
        boolean stackableWithCoupon, int version, OffsetDateTime createdAt, OffsetDateTime updatedAt
    ) {}

    public record VersionRow(
        int version, OffsetDateTime changedAt, Long changedByStaffId, String changedByEmail,
        tools.jackson.databind.JsonNode snapshot
    ) {}

    public record PromotionDetail(PromotionRow promotion, List<VersionRow> versions) {}
}
