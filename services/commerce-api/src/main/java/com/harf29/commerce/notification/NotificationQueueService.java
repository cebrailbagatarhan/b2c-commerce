package com.harf29.commerce.notification;

import com.harf29.commerce.notification.NotificationOutboxRepository.OutboxItem;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationQueueService {
    private final NotificationOutboxRepository outbox;
    private final NotificationProperties properties;
    private final JdbcTemplate jdbc;

    public NotificationQueueService(
        NotificationOutboxRepository outbox,
        NotificationProperties properties,
        JdbcTemplate jdbc
    ) {
        this.outbox = outbox;
        this.properties = properties;
        this.jdbc = jdbc;
    }

    @Transactional
    public OutboxItem claim() {
        return outbox.claimNext(now()).orElse(null);
    }

    @Transactional
    public void sent(long id) {
        outbox.markSent(id, now());
    }

    @Transactional
    public void failed(OutboxItem item, String error) {
        int maxAttempts = Math.max(1, properties.getMaxAttempts());
        boolean dead = item.attempts() >= maxAttempts;
        long base = Math.max(1, properties.getBaseBackoffSeconds());
        long max = Math.max(base, properties.getMaxBackoffSeconds());
        int exponent = Math.min(20, Math.max(0, item.attempts() - 1));
        long delay = Math.min(max, base * (1L << exponent));
        outbox.retry(item.id(), now().plusSeconds(delay), error, dead);
    }

    @Transactional
    public int recoverStale() {
        int dead = jdbc.update("""
            update notification_outbox
            set status = 'DEAD',
                locked_at = null,
                last_error = coalesce(last_error, 'worker interrupted before completion'),
                updated_at = now()
            where status = 'PROCESSING'
              and locked_at < now() - interval '5 minutes'
              and attempts >= ?
            """, Math.max(1, properties.getMaxAttempts()));
        int retry = jdbc.update("""
            update notification_outbox
            set status = 'RETRY',
                available_at = now(),
                locked_at = null,
                last_error = coalesce(last_error, 'worker interrupted before completion'),
                updated_at = now()
            where status = 'PROCESSING'
              and locked_at < now() - interval '5 minutes'
            """);
        return dead + retry;
    }

    private static final java.util.regex.Pattern EMAIL =
        java.util.regex.Pattern.compile("[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+");

    /** Error text safe to persist: class name plus message with e-mail addresses masked, length-capped. */
    public static String sanitizeError(Throwable error) {
        String message = error.getMessage();
        String text = error.getClass().getSimpleName()
            + (message == null || message.isBlank() ? "" : ": " + message);
        text = EMAIL.matcher(text).replaceAll("[email]");
        return text.length() <= 500 ? text : text.substring(0, 500);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
