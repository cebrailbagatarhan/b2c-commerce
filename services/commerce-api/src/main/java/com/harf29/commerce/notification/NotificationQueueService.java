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
        return jdbc.update("""
            update notification_outbox
            set status = 'RETRY',
                available_at = now(),
                locked_at = null,
                last_error = coalesce(last_error, 'worker interrupted before completion'),
                updated_at = now()
            where status = 'PROCESSING'
              and locked_at < now() - interval '5 minutes'
            """);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
