package com.harf29.commerce.support;

import static com.harf29.commerce.orderops.OperationInput.bad;
import static com.harf29.commerce.orderops.OperationInput.conflict;
import static com.harf29.commerce.orderops.OperationInput.key;
import static com.harf29.commerce.orderops.OperationInput.missing;
import static com.harf29.commerce.orderops.OperationInput.text;

import com.harf29.commerce.notification.NotificationOutboxRepository;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Queues a staff-written message to the customer through the existing notification outbox. This
 * only creates a queued record; delivery depends on the notification worker and mail provider.
 */
@Service
public class SupportMessageService {
    static final String TEMPLATE = "SUPPORT_MESSAGE";

    private final JdbcTemplate jdbc;
    private final NotificationOutboxRepository outbox;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;

    public SupportMessageService(
        JdbcTemplate jdbc, NotificationOutboxRepository outbox, StaffAuditRepository audit, ObjectMapper json
    ) {
        this.jdbc = jdbc;
        this.outbox = outbox;
        this.audit = audit;
        this.json = json;
    }

    @Transactional
    public Queued enqueue(long accountId, long staffId, Input input) {
        if (input == null) throw bad("Mesaj gerekli.");
        String body = text(input.body(), 2000, true);
        String requestKey = key(input.requestKey());

        var account = jdbc.query("select email, status from customer_accounts where id = ? for update",
            (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, accountId)
            .stream().findFirst().orElseThrow(() -> missing());
        if (!"ACTIVE".equals(account[1])) throw conflict("Yalnızca etkin hesaplara mesaj kuyruğa alınabilir.");

        String eventKey = "SUPPORT_MESSAGE:" + accountId + ":" + requestKey;
        var existing = jdbc.query(
            "select id, status, payload->>'staffId' as staff, payload->>'message' as message from notification_outbox where event_key = ?",
            (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)}, eventKey);
        if (!existing.isEmpty()) {
            String[] old = existing.getFirst();
            // A sent message has its payload wiped, so only compare while the payload is still present.
            if (old[3] != null && (!old[3].equals(body) || !Long.toString(staffId).equals(old[2]))) {
                throw conflict("Bu istek anahtarı farklı bir mesaj için kullanılmış.");
            }
            return new Queued(Long.parseLong(old[0]), old[1], true);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", body);
        payload.put("staffId", staffId);
        outbox.enqueue(eventKey, accountId, account[0], TEMPLATE, json.writeValueAsString(payload));
        Long id = jdbc.queryForObject("select id from notification_outbox where event_key = ?", Long.class, eventKey);
        // Audit carries ids only; the message text lives solely in the (customer-bound) outbox payload.
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("notificationId", id);
        if (input.cannedReplyId() != null) meta.put("cannedReplyId", input.cannedReplyId());
        audit.record(staffId, "SUPPORT_MESSAGE_QUEUED", "CUSTOMER", Long.toString(accountId), meta);
        return new Queued(id, "PENDING", false);
    }

    public record Input(String requestKey, String body, Long cannedReplyId) {}

    /** {@code duplicate} is true when the request key was already used (nothing new was queued). */
    public record Queued(long notificationId, String status, boolean duplicate) {}
}
