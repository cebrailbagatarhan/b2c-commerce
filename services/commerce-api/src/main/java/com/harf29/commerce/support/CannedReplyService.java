package com.harf29.commerce.support;

import static com.harf29.commerce.orderops.OperationInput.bad;
import static com.harf29.commerce.orderops.OperationInput.conflict;
import static com.harf29.commerce.orderops.OperationInput.missing;
import static com.harf29.commerce.orderops.OperationInput.text;

import com.harf29.commerce.brand.BrandProperties;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reusable support reply templates. Placeholders are rendered from a fixed set of safe fields only. */
@Service
public class CannedReplyService {
    /** The only placeholders that are ever substituted. */
    static final Set<String> PLACEHOLDERS = Set.of("musteriAdi", "siparisNo", "siparisDurumu", "takipNo", "personelAdi");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z][A-Za-z0-9]*)\\s*}}");
    private static final Map<String, String> ORDER_STATUS = Map.of(
        "AWAITING_PAYMENT", "Ödeme bekliyor", "PAID", "Ödendi", "PAYMENT_REVIEW", "Ödeme inceleniyor",
        "CANCELLED", "İptal edildi", "EXPIRED", "Süresi doldu");

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final BrandProperties brand;

    public CannedReplyService(JdbcTemplate jdbc, StaffAuditRepository audit, BrandProperties brand) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.brand = brand;
    }

    @Transactional(readOnly = true)
    public List<Reply> list(boolean includeInactive) {
        return jdbc.query("""
            select id, title, category, body, active, version, created_at, updated_at
            from support_canned_replies
            where (? or active)
            order by category, title, id
            """, (rs, i) -> map(rs), includeInactive);
    }

    @Transactional
    public Reply create(long staffId, Input input) {
        Valid valid = validate(input);
        Long id = jdbc.queryForObject("""
            insert into support_canned_replies(title, category, body, active, created_by_staff_id, updated_by_staff_id)
            values (?, ?, ?, ?, ?, ?) returning id
            """, Long.class, valid.title(), valid.category(), valid.body(), valid.active(), staffId, staffId);
        audit.record(staffId, "CANNED_REPLY_CREATED", "CANNED_REPLY", Long.toString(id), Map.of("replyId", id));
        return get(id);
    }

    @Transactional
    public Reply update(long id, long staffId, Input input) {
        Valid valid = validate(input);
        if (input.version() == null || input.version() < 0) throw bad("Sürüm gerekli.");
        int changed = jdbc.update("""
            update support_canned_replies
            set title = ?, category = ?, body = ?, active = ?, version = version + 1,
                updated_by_staff_id = ?, updated_at = now()
            where id = ? and version = ?
            """, valid.title(), valid.category(), valid.body(), valid.active(), staffId, id, input.version());
        if (changed == 0) {
            get(id);
            throw conflict("Hazır yanıt başka biri tarafından değiştirildi. Sayfayı yenileyin.");
        }
        audit.record(staffId, "CANNED_REPLY_UPDATED", "CANNED_REPLY", Long.toString(id), Map.of("replyId", id));
        return get(id);
    }

    @Transactional
    public void delete(long id, long staffId) {
        if (jdbc.update("delete from support_canned_replies where id = ?", id) == 0) throw missing();
        audit.record(staffId, "CANNED_REPLY_DELETED", "CANNED_REPLY", Long.toString(id), Map.of("replyId", id));
    }

    /**
     * Renders a template for the given customer/order context. Unknown placeholders and
     * placeholders without data are left untouched and reported in {@code unresolved}.
     */
    @Transactional(readOnly = true)
    public Rendered render(long id, long staffId, Long accountId, String orderKey) {
        Reply reply = get(id);
        if (!reply.active()) throw conflict("Bu hazır yanıt pasif.");
        Context context = context(staffId, accountId, orderKey);
        return renderText(reply.body(), context);
    }

    static Rendered renderText(String template, Context context) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        Set<String> unresolved = new LinkedHashSet<>();
        while (matcher.find()) {
            String name = matcher.group(1);
            String value = PLACEHOLDERS.contains(name) ? context.values().get(name) : null;
            if (value == null) {
                unresolved.add(name);
                matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group()));
            } else {
                matcher.appendReplacement(out, Matcher.quoteReplacement(value));
            }
        }
        matcher.appendTail(out);
        return new Rendered(out.toString(), new ArrayList<>(unresolved));
    }

    /** Plain-text safe value: control characters removed, braces dropped so values never form placeholders. */
    static String clean(String value) {
        if (value == null) return null;
        String cleaned = value.replaceAll("[\\p{Cntrl}\\s]+", " ").replace("{", "").replace("}", "").strip();
        if (cleaned.length() > 120) cleaned = cleaned.substring(0, 120);
        return cleaned.isEmpty() ? null : cleaned;
    }

    private Context context(long staffId, Long accountId, String orderKey) {
        Map<String, String> values = new java.util.HashMap<>();
        Long resolvedAccount = accountId;
        if (orderKey != null && !orderKey.isBlank()) {
            var order = jdbc.query("select account_id, order_key, status from commerce_orders where order_key = ?",
                (rs, i) -> new String[] {Long.toString(rs.getLong(1)), rs.getString(2), rs.getString(3)}, orderKey.strip())
                .stream().findFirst().orElseThrow(() -> missing());
            long orderAccount = Long.parseLong(order[0]);
            if (resolvedAccount != null && resolvedAccount != orderAccount) throw bad("Sipariş bu müşteriye ait değil.");
            resolvedAccount = orderAccount;
            values.put("siparisNo", clean(order[1]));
            values.put("siparisDurumu", ORDER_STATUS.getOrDefault(order[2], null));
            jdbc.query("""
                select tracking_number from commerce_shipments s join commerce_orders o on o.id = s.order_id
                where o.order_key = ? and s.tracking_number is not null and s.tracking_number <> ''
                order by s.id desc limit 1
                """, (rs, i) -> rs.getString(1), order[1]).stream().findFirst()
                .ifPresent(tracking -> values.put("takipNo", clean(tracking)));
        }
        if (resolvedAccount != null) {
            var account = jdbc.query("select full_name, status from customer_accounts where id = ?",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, resolvedAccount)
                .stream().findFirst().orElseThrow(() -> missing());
            String name = "DELETED".equals(account[1]) ? null : clean(account[0]);
            values.put("musteriAdi", name == null ? "Müşterimiz" : name);
        }
        String staffName = jdbc.query("select coalesce(nullif(display_name, ''), ?) from staff_accounts where id = ?",
            (rs, i) -> rs.getString(1), brand.getBrandName() + " Müşteri Hizmetleri", staffId).stream().findFirst().orElse(null);
        values.put("personelAdi", clean(staffName));
        values.values().removeIf(java.util.Objects::isNull);
        return new Context(values);
    }

    private Reply get(long id) {
        return jdbc.query("""
            select id, title, category, body, active, version, created_at, updated_at
            from support_canned_replies where id = ?
            """, (rs, i) -> map(rs), id).stream().findFirst().orElseThrow(() -> missing());
    }

    private Valid validate(Input input) {
        if (input == null) throw bad("Hazır yanıt bilgisi gerekli.");
        return new Valid(
            text(input.title(), 120, true), text(input.category(), 40, true),
            text(input.body(), 2000, true), input.active() == null || input.active());
    }

    private Reply map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Reply(rs.getLong("id"), rs.getString("title"), rs.getString("category"), rs.getString("body"),
            rs.getBoolean("active"), rs.getInt("version"),
            rs.getObject("created_at", OffsetDateTime.class), rs.getObject("updated_at", OffsetDateTime.class));
    }

    private record Valid(String title, String category, String body, boolean active) {}

    record Context(Map<String, String> values) {}

    public record Reply(
        long id, String title, String category, String body, boolean active, int version,
        OffsetDateTime createdAt, OffsetDateTime updatedAt
    ) {}

    public record Input(String title, String category, String body, Boolean active, Integer version) {}

    public record RenderInput(Long accountId, String orderKey) {}

    public record Rendered(String text, List<String> unresolved) {}
}
