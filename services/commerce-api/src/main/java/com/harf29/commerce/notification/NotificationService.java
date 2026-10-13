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

    public void enqueuePasswordChanged(long accountId, String email) {
        outbox.enqueue(
            "PASSWORD_CHANGED:" + accountId + ":" + java.util.UUID.randomUUID(),
            accountId,
            email,
            "PASSWORD_CHANGED",
            "{}"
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
