package com.harf29.commerce.notification;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationOutboxRepository {
    private final JdbcTemplate jdbc;

    public NotificationOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(
        String eventKey,
        Long accountId,
        String recipientEmail,
        String templateKey,
        String payloadJson
    ) {
        jdbc.update("""
            insert into notification_outbox(
                event_key, account_id, recipient_email, template_key, payload
            )
            values (?, ?, ?, ?, ?::jsonb)
            on conflict (event_key) do nothing
            """,
            eventKey,
            accountId,
            recipientEmail,
            templateKey,
            payloadJson
        );
    }

    /** Due rows are compared with the database clock, the same clock that wrote available_at. */
    public Optional<OutboxItem> claimNext() {
        List<OutboxItem> items = jdbc.query("""
            with candidate as (
                select id
                from notification_outbox
                where status in ('PENDING','RETRY')
                  and available_at <= now()
                order by available_at, id
                for update skip locked
                limit 1
            )
            update notification_outbox n
            set status = 'PROCESSING',
                attempts = attempts + 1,
                locked_at = now(),
                updated_at = now()
            from candidate
            where n.id = candidate.id
            returning n.id, n.event_key, n.account_id, n.recipient_email,
                      n.template_key, n.payload::text as payload_json, n.status,
                      n.attempts, n.available_at, n.locked_at, n.sent_at,
                      n.last_error, n.created_at, n.updated_at, n.delivery_attempted_at
            """, this::map);
        return items.stream().findFirst();
    }

    /**
     * Durable "the provider call may now happen" marker. Returns false when the row is no longer
     * PROCESSING (e.g. stale recovery got there first), in which case the caller must not send.
     */
    public boolean markDeliveryAttempt(long id) {
        return jdbc.update("""
            update notification_outbox
            set delivery_attempted_at = now(), updated_at = now()
            where id = ? and status = 'PROCESSING' and delivery_attempted_at is null
            """, id) == 1;
    }

    /** Operator decision for a row whose delivery outcome is unknown. */
    public boolean resolveUnknown(long id, boolean resend) {
        if (resend) {
            return jdbc.update("""
                update notification_outbox
                set status = 'RETRY', available_at = now(), locked_at = null,
                    delivery_attempted_at = null, last_error = null, updated_at = now()
                where id = ? and status = 'UNKNOWN_DELIVERY'
                """, id) == 1;
        }
        return jdbc.update("""
            update notification_outbox
            set status = 'SENT', sent_at = coalesce(delivery_attempted_at, now()), locked_at = null,
                last_error = null, payload = '{}'::jsonb, updated_at = now()
            where id = ? and status = 'UNKNOWN_DELIVERY'
            """, id) == 1;
    }

    public void markSent(long id, OffsetDateTime sentAt) {
        jdbc.update("""
            update notification_outbox
            set status = 'SENT',
                sent_at = ?,
                locked_at = null,
                last_error = null,
                payload = '{}'::jsonb,
                updated_at = now()
            where id = ?
            """, sentAt, id);
    }

    public void retry(
        long id,
        OffsetDateTime nextAttemptAt,
        String error,
        boolean dead
    ) {
        jdbc.update("""
            update notification_outbox
            set status = ?,
                available_at = ?,
                locked_at = null,
                delivery_attempted_at = null,
                last_error = ?,
                updated_at = now()
            where id = ?
            """,
            dead ? "DEAD" : "RETRY",
            nextAttemptAt,
            trim(error),
            id
        );
    }

    /** Permanent failure: DEAD without further attempts. Only a row this worker still holds. */
    public boolean markDead(long id, String error) {
        return jdbc.update("""
            update notification_outbox
            set status = 'DEAD', locked_at = null, delivery_attempted_at = null,
                last_error = ?, updated_at = now()
            where id = ? and status = 'PROCESSING'
            """, trim(error), id) == 1;
    }

    /** Ambiguous provider outcome: keeps delivery_attempted_at so the row is never auto-resent. */
    public boolean markUnknown(long id, String error) {
        return jdbc.update("""
            update notification_outbox
            set status = 'UNKNOWN_DELIVERY', locked_at = null, last_error = ?, updated_at = now()
            where id = ? and status = 'PROCESSING'
            """, trim(error), id) == 1;
    }

    public boolean manualRetry(long id) {
        return jdbc.update("""
            update notification_outbox
            set status = 'RETRY',
                available_at = now(),
                locked_at = null,
                delivery_attempted_at = null,
                last_error = null,
                updated_at = now()
            where id = ?
              and status in ('DEAD','RETRY')
            """, id) == 1;
    }

    public List<OutboxItem> recent(int limit) {
        return jdbc.query("""
            select id, event_key, account_id, recipient_email,
                   template_key, payload::text as payload_json, status,
                   attempts, available_at, locked_at, sent_at,
                   last_error, created_at, updated_at, delivery_attempted_at
            from notification_outbox
            order by created_at desc, id desc
            limit ?
            """, this::map, Math.max(1, Math.min(limit, 200)));
    }

    private OutboxItem map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new OutboxItem(
            rs.getLong("id"),
            rs.getString("event_key"),
            (Long) rs.getObject("account_id"),
            rs.getString("recipient_email"),
            rs.getString("template_key"),
            rs.getString("payload_json"),
            rs.getString("status"),
            rs.getInt("attempts"),
            rs.getObject("available_at", OffsetDateTime.class),
            rs.getObject("locked_at", OffsetDateTime.class),
            rs.getObject("sent_at", OffsetDateTime.class),
            rs.getString("last_error"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class),
            rs.getObject("delivery_attempted_at", OffsetDateTime.class)
        );
    }

    private String trim(String value) {
        if (value == null) return null;
        return value.length() <= 1000 ? value : value.substring(0, 1000);
    }

    public record OutboxItem(
        long id,
        String eventKey,
        Long accountId,
        String recipientEmail,
        String templateKey,
        String payloadJson,
        String status,
        int attempts,
        OffsetDateTime availableAt,
        OffsetDateTime lockedAt,
        OffsetDateTime sentAt,
        String lastError,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        OffsetDateTime deliveryAttemptedAt
    ) {}
}
