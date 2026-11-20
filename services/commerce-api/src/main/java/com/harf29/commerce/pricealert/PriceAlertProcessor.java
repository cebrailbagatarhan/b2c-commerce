package com.harf29.commerce.pricealert;

import com.harf29.commerce.notification.NotificationOutboxRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns pending price_alert_events into notification_outbox rows. The event only says "this SKU's price may
 * have dropped"; the decision uses the live price at processing time. A subscription qualifies when the
 * current public price is at or below its target, or (no target) below the price it was created at. Each
 * qualifying subscription is moved to NOTIFIED in the same transaction that enqueues its notification, using
 * the subscription id as the idempotent event key, so retries and parallel workers never double-send.
 */
@Service
public class PriceAlertProcessor {
    private final JdbcTemplate jdbc;
    private final PriceAlertProperties properties;
    private final NotificationOutboxRepository outbox;
    private final ObjectMapper json;

    public PriceAlertProcessor(
        JdbcTemplate jdbc,
        PriceAlertProperties properties,
        NotificationOutboxRepository outbox,
        ObjectMapper json
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.outbox = outbox;
        this.json = json;
    }

    /** Short committed lease on the next due event; events past max attempts are parked as DEAD. */
    @Transactional
    public Optional<Long> claim() {
        List<long[]> rows = jdbc.query("""
            with c as materialized (
                select id from price_alert_events
                where processed_at is null and available_at <= now()
                order by id
                for update skip locked
                limit 1
            )
            update price_alert_events e
            set attempts = e.attempts + 1,
                available_at = now() + make_interval(secs => ?)
            from c
            where e.id = c.id
            returning e.id, e.attempts
            """,
            (rs, rowNum) -> new long[] {rs.getLong(1), rs.getLong(2)},
            (double) Math.max(1, properties.getLeaseSeconds()));
        if (rows.isEmpty()) return Optional.empty();
        long id = rows.getFirst()[0];
        if (rows.getFirst()[1] > Math.max(1, properties.getMaxAttempts())) {
            jdbc.update("""
                update price_alert_events
                set processed_at = now(), outcome = 'DEAD'
                where id = ? and processed_at is null
                """, id);
            return Optional.of(-id);
        }
        return Optional.of(id);
    }

    /** @return number of subscriptions queued for notification. */
    @Transactional
    public int process(long eventId) {
        Optional<Long> skuId = jdbc.query("""
            select sku_id from price_alert_events
            where id = ? and processed_at is null
            for update
            """, (rs, rowNum) -> rs.getLong(1), eventId).stream().findFirst();
        if (skuId.isEmpty()) return 0; // already handled by another worker

        List<Product> product = jdbc.query("""
            select p.name, p.slug, s.public_price
            from catalog_skus s
            join catalog_products p on p.id = s.product_id
            where s.id = ?
              and s.is_active and s.public_price is not null
              and p.is_active and p.publication_status = 'PUBLISHED'
              and p.published_at <= now()
            """, (rs, rowNum) -> new Product(rs.getString("name"), rs.getString("slug"),
                rs.getBigDecimal("public_price")), skuId.get());

        if (product.isEmpty()) {
            // Scheduled publishing: park the event until the product becomes visible instead of dropping it.
            List<java.sql.Timestamp> scheduled = jdbc.query("""
                select p.published_at
                from catalog_skus s
                join catalog_products p on p.id = s.product_id
                where s.id = ?
                  and s.is_active and s.public_price is not null
                  and p.is_active and p.publication_status = 'PUBLISHED'
                  and p.published_at > now()
                """, (rs, rowNum) -> rs.getTimestamp(1), skuId.get());
            if (!scheduled.isEmpty()) {
                jdbc.update("""
                    update price_alert_events
                    set available_at = ?, attempts = 0
                    where id = ? and processed_at is null
                    """, new java.sql.Timestamp(scheduled.getFirst().getTime() + 1000), eventId);
                return 0;
            }
            // Unpublished or inactive: keep subscriptions ACTIVE, send nothing. Publishing re-triggers.
            finish(eventId, "SKIPPED", 0);
            return 0;
        }

        Product current = product.getFirst();
        List<Subscriber> subscribers = jdbc.query("""
            select sub.id, a.id as account_id, a.email, sub.price_at_subscription
            from price_alert_subscriptions sub
            join customer_accounts a on a.id = sub.account_id
            where sub.sku_id = ?
              and sub.status = 'ACTIVE'
              and a.status = 'ACTIVE'
              and a.email_verified_at is not null
              and ((sub.target_price is not null and ?::numeric <= sub.target_price)
                or (sub.target_price is null and ?::numeric < sub.price_at_subscription))
            order by sub.id
            for update of sub
            """, (rs, rowNum) -> new Subscriber(rs.getLong("id"), rs.getLong("account_id"), rs.getString("email"),
                rs.getBigDecimal("price_at_subscription")),
            skuId.get(), current.price(), current.price());

        for (Subscriber subscriber : subscribers) {
            String payload = json.writeValueAsString(Map.of(
                "productName", current.name(),
                "productSlug", current.slug(),
                "newPrice", current.price().setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString(),
                "previousPrice", subscriber.baseline().toPlainString()
            ));
            outbox.enqueue(
                "PRICE_DROP:" + subscriber.id(),
                subscriber.accountId(),
                subscriber.email(),
                "PRICE_DROP",
                payload
            );
            jdbc.update("""
                update price_alert_subscriptions
                set status = 'NOTIFIED', notified_at = now(), notified_price = ?, updated_at = now()
                where id = ? and status = 'ACTIVE'
                """, current.price(), subscriber.id());
        }
        finish(eventId, subscribers.isEmpty() ? "SKIPPED" : "NOTIFIED", subscribers.size());
        return subscribers.size();
    }

    @Transactional
    public void recordFailure(long eventId, String error) {
        jdbc.update("""
            update price_alert_events
            set last_error = left(?, 500)
            where id = ? and processed_at is null
            """, error, eventId);
    }

    private void finish(long eventId, String outcome, int count) {
        jdbc.update("""
            update price_alert_events
            set processed_at = now(), outcome = ?, notified_count = ?, last_error = null
            where id = ?
            """, outcome, count, eventId);
    }

    private record Product(String name, String slug, BigDecimal price) {}

    private record Subscriber(long id, long accountId, String email, BigDecimal baseline) {}
}
