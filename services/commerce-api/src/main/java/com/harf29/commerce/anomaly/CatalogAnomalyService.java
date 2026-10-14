package com.harf29.commerce.anomaly;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Admin read/review side of catalog anomalies. Contains no customer data. */
@Service
public class CatalogAnomalyService {
    public static final Set<String> TYPES = Set.of("STOCK_DROP", "STOCK_JUMP", "NEGATIVE_STOCK",
        "PRICE_INCREASE", "PRICE_DROP", "PRICE_ZERO", "SKU_DEACTIVATED_WITH_OPEN_ORDERS");
    private static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    public record Anomaly(
        long id, String type, String severity, String source, Long skuId, Long productId, String skuCode,
        String productName, BigDecimal oldValue, BigDecimal newValue, BigDecimal changePercent,
        JsonNode detail, OffsetDateTime createdAt, OffsetDateTime reviewedAt, Long reviewedBy,
        String reviewedByName, String reviewNote
    ) {}

    public record Page(List<Anomaly> items, long total, int page, int size) {}

    public record Summary(long unreviewedCritical, long unreviewedWarning, long unreviewedTotal, OffsetDateTime oldestUnreviewedCritical) {}

    public record ReviewInput(String note) {}

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;

    public CatalogAnomalyService(JdbcTemplate jdbc, StaffAuditRepository audit, ObjectMapper json) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Page list(String type, String severity, String reviewed, LocalDate from, LocalDate to, int page, int size) {
        if (type != null && !type.isBlank() && !TYPES.contains(type)) throw bad("Geçersiz uyarı türü.");
        if (severity != null && !severity.isBlank() && !Set.of("WARNING", "CRITICAL").contains(severity)) throw bad("Geçersiz önem düzeyi.");
        String state = reviewed == null || reviewed.isBlank() ? "ALL" : reviewed;
        if (!Set.of("ALL", "UNREVIEWED", "REVIEWED").contains(state)) throw bad("Geçersiz inceleme durumu.");
        if (page < 0 || page > 100000 || size < 1 || size > 100) throw bad("Geçersiz sayfa.");
        if (from != null && to != null && to.isBefore(from)) throw bad("Bitiş tarihi başlangıçtan önce olamaz.");

        StringBuilder where = new StringBuilder(" where 1=1");
        List<Object> args = new ArrayList<>();
        if (type != null && !type.isBlank()) { where.append(" and a.anomaly_type = ?"); args.add(type); }
        if (severity != null && !severity.isBlank()) { where.append(" and a.severity = ?"); args.add(severity); }
        if ("UNREVIEWED".equals(state)) where.append(" and a.reviewed_at is null");
        if ("REVIEWED".equals(state)) where.append(" and a.reviewed_at is not null");
        if (from != null) { where.append(" and a.created_at >= ?"); args.add(from.atStartOfDay(ZONE).toOffsetDateTime()); }
        if (to != null) { where.append(" and a.created_at < ?"); args.add(to.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime()); }

        Long total = jdbc.queryForObject("select count(*) from catalog_anomalies a" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) page * size);
        List<Anomaly> items = jdbc.query("""
            select a.*, coalesce(st.display_name, st.email) as reviewer
            from catalog_anomalies a
            left join staff_accounts st on st.id = a.reviewed_by
            """ + where + " order by a.created_at desc, a.id desc limit ? offset ?",
            (rs, n) -> map(rs), pageArgs.toArray());
        return new Page(items, total == null ? 0 : total, page, size);
    }

    @Transactional(readOnly = true)
    public Summary summary() {
        return jdbc.queryForObject("""
            select count(*) filter (where severity = 'CRITICAL') as critical,
                   count(*) filter (where severity = 'WARNING') as warning,
                   count(*) as total,
                   min(created_at) filter (where severity = 'CRITICAL') as oldest
            from catalog_anomalies where reviewed_at is null
            """,
            (rs, n) -> new Summary(rs.getLong("critical"), rs.getLong("warning"), rs.getLong("total"),
                rs.getObject("oldest", OffsetDateTime.class)));
    }

    /** Idempotent: reviewing an already reviewed anomaly changes nothing and writes no audit row. */
    @Transactional
    public Anomaly review(long staffId, long id, ReviewInput input) {
        String note = input == null || input.note() == null ? null : input.note().strip();
        if (note != null && note.isEmpty()) note = null;
        if (note != null && note.length() > 500) throw bad("Not en fazla 500 karakter olabilir.");
        if (note != null && note.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
            throw bad("Not geçersiz karakter içeriyor.");
        }
        List<Long> locked = jdbc.queryForList("select id from catalog_anomalies where id = ? for update", Long.class, id);
        if (locked.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Uyarı bulunamadı.");
        int changed = jdbc.update("""
            update catalog_anomalies
            set reviewed_at = now(), reviewed_by = ?, review_note = ?
            where id = ? and reviewed_at is null
            """, staffId, note, id);
        if (changed == 1) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("hasNote", note != null);
            audit.record(staffId, "CATALOG_ANOMALY_REVIEWED", "CATALOG_ANOMALY", Long.toString(id), meta);
        }
        return jdbc.query("""
            select a.*, coalesce(st.display_name, st.email) as reviewer
            from catalog_anomalies a left join staff_accounts st on st.id = a.reviewed_by
            where a.id = ?
            """, (rs, n) -> map(rs), id).getFirst();
    }

    private Anomaly map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Anomaly(rs.getLong("id"), rs.getString("anomaly_type"), rs.getString("severity"),
            rs.getString("source"), rs.getObject("sku_id", Long.class), rs.getObject("product_id", Long.class),
            rs.getString("sku_code"), rs.getString("product_name"), rs.getBigDecimal("old_value"),
            rs.getBigDecimal("new_value"), rs.getBigDecimal("change_percent"), json.readTree(rs.getString("detail")),
            rs.getObject("created_at", OffsetDateTime.class), rs.getObject("reviewed_at", OffsetDateTime.class),
            rs.getObject("reviewed_by", Long.class), rs.getString("reviewer"), rs.getString("review_note"));
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
