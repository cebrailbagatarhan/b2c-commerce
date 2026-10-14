package com.harf29.commerce.support;

import static com.harf29.commerce.orderops.OperationInput.bad;
import static com.harf29.commerce.orderops.OperationInput.conflict;
import static com.harf29.commerce.orderops.OperationInput.key;
import static com.harf29.commerce.orderops.OperationInput.missing;
import static com.harf29.commerce.orderops.OperationInput.text;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Internal support notes on a customer account. Authorization (roles) is enforced by the
 * controller's @PreAuthorize; the edit window and authorship rules live here. Audit rows carry
 * ids only, never the note text.
 */
@Service
public class SupportNoteService {
    static final int EDIT_WINDOW_MINUTES = 15;

    private final JdbcTemplate jdbc;
    private final StaffAuditRepository audit;

    public SupportNoteService(JdbcTemplate jdbc, StaffAuditRepository audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Note> list(long accountId, long viewerStaffId) {
        requireAccount(accountId, false);
        return jdbc.query(baseSelect() + " where n.account_id = ? and n.deleted_at is null order by n.created_at desc, n.id desc limit 200",
            (rs, i) -> map(rs, viewerStaffId), accountId);
    }

    @Transactional
    public Note create(long accountId, long staffId, CreateInput input) {
        if (input == null) throw bad("Not gerekli.");
        String body = text(input.body(), 2000, true);
        String requestKey = key(input.requestKey());
        requireAccount(accountId, true);
        Long orderId = orderId(accountId, input.orderKey());

        var existing = jdbc.query(
            "select id, body, author_staff_id, order_id from customer_support_notes where account_id = ? and request_key = ?",
            (rs, i) -> new Existing(rs.getLong(1), rs.getString(2), rs.getObject(3, Long.class), rs.getObject(4, Long.class)),
            accountId, requestKey);
        if (!existing.isEmpty()) {
            Existing old = existing.getFirst();
            if (!old.body().equals(body) || !Objects.equals(old.staffId(), staffId)
                || !Objects.equals(old.orderId(), orderId)) {
                throw conflict("Bu istek anahtarı farklı bir not için kullanılmış.");
            }
            return find(old.id(), staffId);
        }
        Long id = jdbc.queryForObject("""
            insert into customer_support_notes(account_id, order_id, author_staff_id, request_key, body)
            values (?, ?, ?, ?, ?) returning id
            """, Long.class, accountId, orderId, staffId, requestKey, body);
        audit.record(staffId, "SUPPORT_NOTE_ADDED", "CUSTOMER", Long.toString(accountId), auditMeta(id, orderId));
        return find(id, staffId);
    }

    @Transactional
    public Note edit(long noteId, long staffId, EditInput input) {
        if (input == null) throw bad("Not gerekli.");
        String body = text(input.body(), 2000, true);
        Row row = lock(noteId);
        if (!Objects.equals(row.authorId(), staffId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Notu yalnızca yazan personel düzenleyebilir.");
        }
        int changed = jdbc.update("""
            update customer_support_notes set body = ?, edited_at = now()
            where id = ? and deleted_at is null
              and created_at > now() - make_interval(mins => ?)
            """, body, noteId, EDIT_WINDOW_MINUTES);
        if (changed == 0) {
            throw conflict("Not yalnızca oluşturulduktan sonraki " + EDIT_WINDOW_MINUTES + " dakika içinde düzenlenebilir.");
        }
        audit.record(staffId, "SUPPORT_NOTE_EDITED", "CUSTOMER", Long.toString(row.accountId()), auditMeta(noteId, row.orderId()));
        return find(noteId, staffId);
    }

    /** Soft delete; the caller must be ADMIN (checked by the controller). */
    @Transactional
    public void delete(long noteId, long staffId) {
        Row row = lock(noteId);
        jdbc.update("""
            update customer_support_notes set deleted_at = now(), deleted_by_staff_id = ?
            where id = ? and deleted_at is null
            """, staffId, noteId);
        audit.record(staffId, "SUPPORT_NOTE_DELETED", "CUSTOMER", Long.toString(row.accountId()), auditMeta(noteId, row.orderId()));
    }

    private Map<String, Object> auditMeta(Long noteId, Long orderId) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("noteId", noteId);
        if (orderId != null) meta.put("orderId", orderId);
        return meta;
    }

    private Row lock(long noteId) {
        return jdbc.query("""
            select account_id, author_staff_id, order_id from customer_support_notes
            where id = ? and deleted_at is null for update
            """, (rs, i) -> new Row(rs.getLong(1), rs.getObject(2, Long.class), rs.getObject(3, Long.class)), noteId)
            .stream().findFirst().orElseThrow(() -> missing());
    }

    private Note find(long noteId, long viewerStaffId) {
        return jdbc.query(baseSelect() + " where n.id = ?", (rs, i) -> map(rs, viewerStaffId), noteId)
            .stream().findFirst().orElseThrow(() -> missing());
    }

    private String baseSelect() {
        return """
            select n.id, n.account_id, o.order_key, coalesce(s.display_name, s.email) as author,
                   n.author_staff_id, n.body, n.created_at, n.edited_at,
                   (n.created_at > now() - make_interval(mins => %d)) as in_window
            from customer_support_notes n
            left join commerce_orders o on o.id = n.order_id
            left join staff_accounts s on s.id = n.author_staff_id
            """.formatted(EDIT_WINDOW_MINUTES);
    }

    private Note map(java.sql.ResultSet rs, long viewer) throws java.sql.SQLException {
        Long authorId = rs.getObject("author_staff_id", Long.class);
        boolean own = Objects.equals(authorId, viewer);
        return new Note(
            rs.getLong("id"), rs.getLong("account_id"), rs.getString("order_key"), rs.getString("author"),
            rs.getString("body"), rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("edited_at", OffsetDateTime.class), own && rs.getBoolean("in_window"));
    }

    private void requireAccount(long accountId, boolean writable) {
        String status = jdbc.query("select status from customer_accounts where id = ?",
            (rs, i) -> rs.getString(1), accountId).stream().findFirst().orElseThrow(() -> missing());
        if (writable && "DELETED".equals(status)) throw conflict("Silinmiş hesaba not eklenemez.");
    }

    private Long orderId(long accountId, String orderKey) {
        if (orderKey == null || orderKey.isBlank()) return null;
        return jdbc.query("select id from commerce_orders where order_key = ? and account_id = ?",
            (rs, i) -> rs.getLong(1), orderKey.strip(), accountId).stream().findFirst()
            .orElseThrow(() -> bad("Sipariş bu müşteriye ait değil."));
    }

    private record Existing(long id, String body, Long staffId, Long orderId) {}

    private record Row(long accountId, Long authorId, Long orderId) {}

    public record Note(
        long id, long accountId, String orderKey, String authorName, String body,
        OffsetDateTime createdAt, OffsetDateTime editedAt, boolean editable
    ) {}

    public record CreateInput(String requestKey, String body, String orderKey) {}

    public record EditInput(String body) {}
}
