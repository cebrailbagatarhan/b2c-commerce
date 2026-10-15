package com.harf29.commerce.approval;

import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.staff.StaffPrincipal;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Four-eyes approvals. Rules enforced here (not in the UI):
 * the requester can never approve their own request, only ADMIN or MANAGEMENT may decide,
 * a request that passed its expiry is never executed, and the decision plus its effect
 * (the executor) commit atomically: an executor failure leaves the request PENDING.
 * Audit metadata carries identifiers and amounts only, never the payload text or the note.
 */
@Service
public class ApprovalService {
    public static final String TYPE_REFUND = "REFUND";
    public static final String TYPE_STAFF_PASSWORD_RESET = "STAFF_PASSWORD_RESET";
    public static final String TYPE_STAFF_ROLE_ESCALATION = "STAFF_ROLE_ESCALATION";
    public static final String TYPE_STAFF_TWO_FACTOR_RESET = "STAFF_TWO_FACTOR_RESET";
    static final Set<String> APPROVER_ROLES = Set.of("ADMIN", "MANAGEMENT");
    static final String TARGET = "APPROVAL";
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ApprovalService.class);

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;
    private final ApprovalProperties properties;
    private final ObjectMapper json;
    private final ObjectProvider<ApprovalExecutor> executors;
    private final TransactionTemplate tx;

    public ApprovalService(
        JdbcTemplate jdbc,
        StaffAuditRepository audit,
        ApprovalProperties properties,
        ObjectMapper json,
        ObjectProvider<ApprovalExecutor> executors,
        PlatformTransactionManager transactionManager
    ) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.properties = properties;
        this.json = json;
        this.executors = executors;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public ApprovalProperties properties() {
        return properties;
    }

    // ---- request --------------------------------------------------------------------------

    /** Joins the caller's transaction so the subject change and its approval request commit together. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Requested request(
        String type,
        String subjectRef,
        Map<String, Object> payload,
        BigDecimal amount,
        String currency,
        long requestedBy
    ) {
        String key = "apr_" + UUID.randomUUID();
        var inserted = jdbc.query("""
            insert into approval_requests(approval_key, type, subject_ref, payload, amount, currency,
                                          requested_by_staff_id, expires_at)
            values (?, ?, ?, ?::jsonb, ?, ?, ?, now() + (? * interval '1 hour'))
            on conflict (type, subject_ref) where status = 'PENDING' do nothing
            returning approval_key
            """, (rs, n) -> rs.getString(1), key, type, subjectRef,
            json.writeValueAsString(payload == null ? Map.of() : payload), amount, currency, requestedBy,
            properties.getExpiryHours());
        if (inserted.isEmpty()) {
            String existing = jdbc.queryForObject(
                "select approval_key from approval_requests where type = ? and subject_ref = ? and status = 'PENDING'",
                String.class, type, subjectRef);
            return new Requested(get(existing), false);
        }
        audit.record(requestedBy, "APPROVAL_REQUEST", TARGET, key, auditMeta(type, subjectRef, amount, 0));
        return new Requested(get(key), true);
    }

    // ---- decisions ------------------------------------------------------------------------

    public Decision approve(String approvalKey, Integer version, StaffPrincipal approver, String note) {
        requireApproverRole(approver);
        String cleanNote = note(note, false);
        Outcome outcome = tx.execute(status -> decide(approvalKey, version, approver, cleanNote, true));
        return finish(outcome);
    }

    public Decision reject(String approvalKey, Integer version, StaffPrincipal approver, String note) {
        requireApproverRole(approver);
        String cleanNote = note(note, true);
        Outcome outcome = tx.execute(status -> decide(approvalKey, version, approver, cleanNote, false));
        return finish(outcome);
    }

    private Decision finish(Outcome outcome) {
        if (outcome.expired()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Talebin süresi doldu; işlem yapılmadı. Gerekirse yeni talep oluşturun.");
        }
        if ("APPROVED".equals(outcome.view().status())) {
            try {
                executor(outcome.view().type()).afterApproved(outcome.view());
            } catch (RuntimeException exception) {
                log.warn("Onay sonrası işlem başarısız ({}): {}", outcome.view().type(),
                    exception.getClass().getSimpleName());
            }
        }
        return new Decision(outcome.view(), outcome.result());
    }

    private Outcome decide(String approvalKey, Integer version, StaffPrincipal decider, String note, boolean approve) {
        Row row = lock(approvalKey);
        if (version == null || version != row.version()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Talep başka bir işlemle güncellendi. Sayfayı yenileyin.");
        }
        if (!"PENDING".equals(row.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Bu talep zaten sonuçlandı.");
        }
        if (!row.expiresAt().isAfter(OffsetDateTime.now())) {
            expireLocked(row);
            return new Outcome(null, null, true);
        }
        if (approve && row.requestedBy() != null && row.requestedBy() == decider.staffId()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Kendi talebinizi onaylayamazsınız.");
        }
        String target = approve ? "APPROVED" : "REJECTED";
        jdbc.update("""
            update approval_requests
               set status = ?, decided_by_staff_id = ?, decision_note = ?, decided_at = now(), version = version + 1
             where id = ?
            """, target, decider.staffId(), note.isEmpty() ? null : note, row.id());
        ApprovalView view = get(approvalKey);
        Map<String, Object> result = Map.of();
        if (approve) {
            result = executor(row.type()).onApproved(view, decider.staffId());
        } else {
            executor(row.type()).onRejected(view, decider.staffId(), note);
        }
        audit.record(decider.staffId(), approve ? "APPROVAL_APPROVE" : "APPROVAL_REJECT", TARGET, approvalKey,
            auditMeta(row.type(), row.subjectRef(), row.amount(), note.length()));
        return new Outcome(view, result == null ? Map.of() : result, false);
    }

    // ---- expiry ---------------------------------------------------------------------------

    /** Expires every open request past its deadline; returns how many were expired. */
    public int expireDue() {
        List<String> due = jdbc.queryForList(
            "select approval_key from approval_requests where status = 'PENDING' and expires_at <= now() order by id limit 50",
            String.class);
        int expired = 0;
        for (String key : due) {
            Boolean done = tx.execute(status -> {
                Row row = lock(key);
                if (!"PENDING".equals(row.status()) || row.expiresAt().isAfter(OffsetDateTime.now())) return false;
                expireLocked(row);
                return true;
            });
            if (Boolean.TRUE.equals(done)) expired++;
        }
        return expired;
    }

    private void expireLocked(Row row) {
        jdbc.update("""
            update approval_requests set status = 'EXPIRED', decided_at = now(), version = version + 1 where id = ?
            """, row.id());
        executor(row.type()).onExpired(get(row.key()));
        audit.record(null, "APPROVAL_EXPIRE", TARGET, row.key(), auditMeta(row.type(), row.subjectRef(), row.amount(), 0));
    }

    // ---- reads ----------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page list(String status, int page) {
        String filter = status == null ? "" : status.trim().toUpperCase(java.util.Locale.ROOT);
        if (!filter.isEmpty() && !Set.of("PENDING", "APPROVED", "REJECTED", "EXPIRED").contains(filter)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Durum geçersiz.");
        }
        if (page < 0 || page > 100000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sayfa geçersiz.");
        long total = jdbc.queryForObject(
            "select count(*) from approval_requests where (? = '' or status = ?)", Long.class, filter, filter);
        List<ApprovalView> items = jdbc.query(SELECT + " where (? = '' or a.status = ?) order by a.id desc limit 25 offset ?",
            this::map, filter, filter, (long) page * 25);
        return new Page(items, total, page, 25);
    }

    @Transactional(readOnly = true)
    public ApprovalView get(String approvalKey) {
        return jdbc.query(SELECT + " where a.approval_key = ?", this::map, approvalKey).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Onay talebi bulunamadı."));
    }

    @Transactional(readOnly = true)
    public long pendingCount() {
        return jdbc.queryForObject(
            "select count(*) from approval_requests where status = 'PENDING' and expires_at > now()", Long.class);
    }

    @Transactional(readOnly = true)
    public List<String> pendingKeys(int limit) {
        return jdbc.queryForList(
            "select approval_key from approval_requests where status = 'PENDING' and expires_at > now() order by requested_at limit ?",
            String.class, limit);
    }

    // ---- helpers --------------------------------------------------------------------------

    private static final String SELECT = """
        select a.approval_key, a.type, a.subject_ref, a.payload::text as payload, a.amount, a.currency, a.status,
               a.requested_by_staff_id, rq.email as requested_by_email,
               a.decided_by_staff_id, dc.email as decided_by_email,
               a.decision_note, a.requested_at, a.expires_at, a.decided_at, a.version
          from approval_requests a
          left join staff_accounts rq on rq.id = a.requested_by_staff_id
          left join staff_accounts dc on dc.id = a.decided_by_staff_id
        """;

    private ApprovalView map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = json.readValue(rs.getString("payload"), Map.class);
        return new ApprovalView(
            rs.getString("approval_key"), rs.getString("type"), rs.getString("subject_ref"), payload,
            rs.getBigDecimal("amount"), rs.getString("currency"), rs.getString("status"),
            (Long) rs.getObject("requested_by_staff_id"), rs.getString("requested_by_email"),
            (Long) rs.getObject("decided_by_staff_id"), rs.getString("decided_by_email"),
            rs.getString("decision_note"),
            rs.getObject("requested_at", OffsetDateTime.class), rs.getObject("expires_at", OffsetDateTime.class),
            rs.getObject("decided_at", OffsetDateTime.class), rs.getInt("version")
        );
    }

    private Row lock(String key) {
        return jdbc.query("""
            select id, approval_key, type, subject_ref, amount, status, requested_by_staff_id, expires_at, version
              from approval_requests where approval_key = ? for update
            """, (rs, n) -> new Row(rs.getLong("id"), rs.getString("approval_key"), rs.getString("type"),
            rs.getString("subject_ref"), rs.getBigDecimal("amount"), rs.getString("status"),
            (Long) rs.getObject("requested_by_staff_id"), rs.getObject("expires_at", OffsetDateTime.class),
            rs.getInt("version")), key).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Onay talebi bulunamadı."));
    }

    private ApprovalExecutor executor(String type) {
        return executors.orderedStream().filter(e -> e.type().equals(type)).findFirst()
            .orElseThrow(() -> new IllegalStateException("Onay türü için uygulayıcı yok: " + type));
    }

    private static void requireApproverRole(StaffPrincipal staff) {
        if (staff == null || staff.roles().stream().noneMatch(APPROVER_ROLES::contains)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Onay vermek için ADMIN veya MANAGEMENT rolü gerekir.");
        }
    }

    private static String note(String value, boolean required) {
        String text = value == null ? "" : value.trim();
        if (required && text.length() < 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ret için açıklama gerekir.");
        }
        if (text.length() > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Açıklama en fazla 1000 karakter olabilir.");
        }
        return text;
    }

    private static Map<String, Object> auditMeta(String type, String subject, BigDecimal amount, int noteLength) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("type", type);
        meta.put("subject", subject);
        if (amount != null) meta.put("amount", amount.toPlainString());
        if (noteLength > 0) meta.put("noteLength", noteLength);
        return meta;
    }

    private record Row(
        long id, String key, String type, String subjectRef, BigDecimal amount, String status,
        Long requestedBy, OffsetDateTime expiresAt, int version
    ) {}

    private record Outcome(ApprovalView view, Map<String, Object> result, boolean expired) {}

    public record Requested(ApprovalView approval, boolean created) {}

    public record Decision(ApprovalView approval, Map<String, Object> result) {}

    public record Page(List<ApprovalView> items, long total, int page, int size) {}

    public record ApprovalView(
        String approvalKey, String type, String subjectRef, Map<String, Object> payload,
        BigDecimal amount, String currency, String status,
        Long requestedByStaffId, String requestedByEmail, Long decidedByStaffId, String decidedByEmail,
        String decisionNote, OffsetDateTime requestedAt, OffsetDateTime expiresAt, OffsetDateTime decidedAt,
        int version
    ) {}
}
