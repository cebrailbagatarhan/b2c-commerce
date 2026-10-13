package com.harf29.commerce.staff;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Read-only view over staff_audit_events written by every admin feature. */
@Service
public class StaffAuditQueryService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Europe/Istanbul");
    private static final Pattern SENSITIVE_KEY =
        Pattern.compile("(?i).*(password|passwd|hash|token|secret|authorization|cookie).*");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public StaffAuditQueryService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public AuditPage search(
        Long actorId, String actor, String action, String targetType,
        LocalDate from, LocalDate to, int page, int size
    ) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Başlangıç tarihi bitişten sonra olamaz.");
        }
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        StringBuilder where = new StringBuilder(" where 1=1");
        List<Object> args = new ArrayList<>();
        if (actorId != null) { where.append(" and e.staff_account_id = ?"); args.add(actorId); }
        if (actor != null && !actor.isBlank()) {
            where.append(" and lower(a.email) like ? escape '\\'");
            args.add("%" + StaffRepository.escapeLike(actor.trim().toLowerCase(Locale.ROOT)) + "%");
        }
        if (action != null && !action.isBlank()) {
            where.append(" and e.action ilike ? escape '\\'");
            args.add(StaffRepository.escapeLike(action.trim()) + "%");
        }
        if (targetType != null && !targetType.isBlank()) {
            where.append(" and e.target_type = ?");
            args.add(targetType.trim().toUpperCase(Locale.ROOT));
        }
        if (from != null) {
            where.append(" and e.created_at >= ?");
            args.add(from.atStartOfDay(BUSINESS_ZONE).toOffsetDateTime());
        }
        if (to != null) {
            where.append(" and e.created_at < ?");
            args.add(to.plusDays(1).atStartOfDay(BUSINESS_ZONE).toOffsetDateTime());
        }
        String base = " from staff_audit_events e left join staff_accounts a on a.id = e.staff_account_id";
        Long total = jdbc.queryForObject("select count(*)" + base + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add((long) safePage * safeSize);
        List<AuditEvent> items = jdbc.query(
            "select e.id, e.staff_account_id, a.email as actor_email, e.action, e.target_type,"
                + " e.target_key, e.metadata::text as metadata, e.created_at"
                + base + where + " order by e.created_at desc, e.id desc limit ? offset ?",
            (rs, n) -> new AuditEvent(
                rs.getLong("id"),
                (Long) rs.getObject("staff_account_id"),
                rs.getString("actor_email"),
                rs.getString("action"),
                rs.getString("target_type"),
                rs.getString("target_key"),
                redact(rs.getString("metadata")),
                rs.getObject("created_at", OffsetDateTime.class)
            ),
            pageArgs.toArray()
        );
        return new AuditPage(items, safePage, safeSize, total == null ? 0 : total);
    }

    /** Defense in depth: strip secret-looking keys even though writers must not store them. */
    private Object redact(String raw) {
        try {
            JsonNode node = json.readTree(raw == null ? "{}" : raw);
            scrub(node);
            return json.convertValue(node, Object.class);
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    private void scrub(JsonNode node) {
        if (node instanceof ObjectNode object) {
            List<String> remove = new ArrayList<>();
            object.propertyNames().forEach(name -> {
                if (SENSITIVE_KEY.matcher(name).matches()) remove.add(name);
            });
            remove.forEach(object::remove);
            object.forEach(this::scrub);
        } else if (node != null && node.isArray()) {
            node.forEach(this::scrub);
        }
    }

    public record AuditEvent(
        long id, Long actorId, String actorEmail, String action, String targetType,
        String targetKey, Object metadata, OffsetDateTime createdAt
    ) {}
    public record AuditPage(List<AuditEvent> items, int page, int size, long total) {}
}
