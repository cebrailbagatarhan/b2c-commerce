package com.harf29.commerce.notification;

import com.harf29.commerce.account.TokenCodec;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

@Service
public class NotificationService {
    private final NotificationOutboxRepository outbox;
    private final TokenCodec tokens;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;

    public NotificationService(
        NotificationOutboxRepository outbox,
        TokenCodec tokens,
        ObjectMapper json,
        JdbcTemplate jdbc
    ) {
        this.outbox = outbox;
        this.tokens = tokens;
        this.json = json;
        this.jdbc = jdbc;
    }

    public void enqueueVerification(long accountId, String email, String token) {
        outbox.enqueue(
            "VERIFY_EMAIL:" + accountId + ":" + tokens.sha256(token),
            accountId,
            email,
            "VERIFY_EMAIL",
            json.writeValueAsString(Map.of("token", token))
        );
    }

    public void enqueuePasswordReset(long accountId, String email, String token) {
        outbox.enqueue(
            "PASSWORD_RESET:" + accountId + ":" + tokens.sha256(token),
            accountId,
            email,
            "PASSWORD_RESET",
            json.writeValueAsString(Map.of("token", token))
        );
    }

    /** Sent when someone registers an address that already has a verified account. */
    public void enqueueAccountExists(long accountId, String email, String resetToken) {
        outbox.enqueue(
            "ACCOUNT_EXISTS:" + accountId + ":" + tokens.sha256(resetToken),
            accountId,
            email,
            "ACCOUNT_EXISTS",
            json.writeValueAsString(Map.of("token", resetToken))
        );
    }

    public void enqueuePasswordChanged(long accountId, String email) {
        outbox.enqueue(
            "PASSWORD_CHANGED:" + accountId + ":" + java.util.UUID.randomUUID(),
            accountId,
            email,
            "PASSWORD_CHANGED",
            "{}"
        );
    }

    /** Confirmation link for an e-mail change, sent to the NEW address. */
    public void enqueueEmailChangeConfirm(long accountId, String newEmail, String token) {
        outbox.enqueue(
            "EMAIL_CHANGE_CONFIRM:" + accountId + ":" + tokens.sha256(token),
            accountId,
            newEmail,
            "EMAIL_CHANGE_CONFIRM",
            json.writeValueAsString(Map.of("token", token))
        );
    }

    /** Warning to the OLD address with a cancel link that invalidates the pending change. */
    public void enqueueEmailChangeNotice(long accountId, String oldEmail, String cancelToken, String maskedNewEmail) {
        outbox.enqueue(
            "EMAIL_CHANGE_NOTICE:" + accountId + ":" + tokens.sha256(cancelToken),
            accountId,
            oldEmail,
            "EMAIL_CHANGE_NOTICE",
            json.writeValueAsString(Map.of("token", cancelToken, "newEmailMasked", maskedNewEmail))
        );
    }

    /** After a confirmed change: tells the old address the login e-mail is now a different one. */
    public void enqueueEmailChanged(long accountId, String oldEmail, String maskedNewEmail) {
        enqueueEmailChanged(accountId, oldEmail, maskedNewEmail, null, 0);
    }

    /** Same, with a one-time undo link (undoToken null or hours 0 means no undo window). */
    public void enqueueEmailChanged(
        long accountId, String oldEmail, String maskedNewEmail, String undoToken, long undoHours
    ) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("newEmailMasked", maskedNewEmail);
        if (undoToken != null && undoHours > 0) {
            payload.put("undoToken", undoToken);
            payload.put("undoHours", undoHours);
        }
        outbox.enqueue(
            "EMAIL_CHANGED:" + accountId + ":" + java.util.UUID.randomUUID(),
            accountId,
            oldEmail,
            "EMAIL_CHANGED",
            json.writeValueAsString(payload)
        );
    }

    /** After an undo: tells the restored address what happened and carries a fresh password-reset link. */
    public void enqueueEmailChangeUndone(long accountId, String restoredEmail, String resetToken) {
        outbox.enqueue(
            "EMAIL_CHANGE_UNDONE:" + accountId + ":" + tokens.sha256(resetToken),
            accountId,
            restoredEmail,
            "EMAIL_CHANGE_UNDONE",
            json.writeValueAsString(Map.of("token", resetToken))
        );
    }

    public void enqueueOrderEvent(
        long orderId,
        String templateKey,
        String eventKeySuffix,
        Map<String, Object> payload
    ) {
        OrderRecipient recipient = jdbc.query("""
            select o.account_id, a.email, o.order_key
            from commerce_orders o
            join customer_accounts a on a.id = o.account_id
            where o.id = ? and a.status <> 'DELETED'
            """,
            (rs, rowNum) -> new OrderRecipient(
                rs.getLong("account_id"),
                rs.getString("email"),
                rs.getString("order_key")
            ),
            orderId
        ).stream().findFirst().orElse(null);

        if (recipient == null) return;

        java.util.LinkedHashMap<String, Object> body = new java.util.LinkedHashMap<>(payload);
        body.put("orderKey", recipient.orderKey());

        outbox.enqueue(
            "ORDER:" + orderId + ":" + eventKeySuffix,
            recipient.accountId(),
            recipient.email(),
            templateKey,
            json.writeValueAsString(body)
        );
    }

    private record OrderRecipient(long accountId, String email, String orderKey) {}
}
