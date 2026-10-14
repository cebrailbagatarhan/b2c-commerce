package com.harf29.commerce.payment;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentEventRepository {
    private final JdbcTemplate jdbc;

    public PaymentEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns false when (provider, provider_event_id) was already received. */
    public boolean insertReceived(
        String provider,
        PaymentGateway.NormalizedPaymentEvent event,
        String source,
        String payloadHash
    ) {
        return jdbc.update("""
            insert into payment_provider_events(
                provider, provider_event_id, source, provider_payment_reference,
                order_key, event_status, amount, currency, payload_hash
            )
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict (provider, provider_event_id) do nothing
            """,
            provider,
            event.providerEventId(),
            source,
            event.providerPaymentReference(),
            event.orderKey(),
            event.status().name(),
            event.amount(),
            event.currency(),
            payloadHash
        ) > 0;
    }

    /** Dedup row for a refund notification; returns false when it was already received. */
    public boolean insertRefundReceived(
        String provider,
        PaymentGateway.NormalizedRefundEvent event,
        String payloadHash
    ) {
        return jdbc.update("""
            insert into payment_provider_events(
                provider, provider_event_id, source, provider_payment_reference,
                order_key, event_status, amount, currency, payload_hash, event_kind
            )
            values (?, ?, 'WEBHOOK', ?, ?, ?, ?, ?, ?, 'REFUND')
            on conflict (provider, provider_event_id) do nothing
            """,
            provider,
            event.providerEventId(),
            event.providerRefundReference(),
            event.orderKey(),
            event.status().name(),
            event.amount(),
            event.currency(),
            payloadHash
        ) > 0;
    }

    public void finish(String provider, String eventId, Long attemptId, String outcome) {
        jdbc.update("""
            update payment_provider_events
            set payment_attempt_id = ?, outcome = ?, processed_at = now()
            where provider = ? and provider_event_id = ?
            """, attemptId, outcome, provider, eventId);
    }

    public Optional<String> orderKeyOf(long orderId) {
        return jdbc.query(
            "select order_key from commerce_orders where id = ?",
            (rs, n) -> rs.getString(1),
            orderId
        ).stream().findFirst();
    }

    public List<EventView> listForOrder(String orderKey) {
        return jdbc.query("""
            select e.provider, e.provider_event_id, e.source, e.provider_payment_reference,
                   e.event_status, e.amount, e.currency, e.outcome, e.received_at,
                   e.processed_at, a.attempt_key
            from payment_provider_events e
            left join payment_attempts a on a.id = e.payment_attempt_id
            where e.order_key = ? and e.event_kind = 'PAYMENT'
            order by e.received_at, e.id
            """, (rs, n) -> new EventView(
            rs.getString("provider"),
            rs.getString("provider_event_id"),
            rs.getString("source"),
            rs.getString("provider_payment_reference"),
            rs.getString("event_status"),
            rs.getBigDecimal("amount"),
            rs.getString("currency"),
            rs.getString("outcome"),
            rs.getObject("received_at", OffsetDateTime.class),
            rs.getObject("processed_at", OffsetDateTime.class),
            rs.getString("attempt_key")
        ), orderKey);
    }

    public record EventView(
        String provider,
        String providerEventId,
        String source,
        String providerPaymentReference,
        String status,
        BigDecimal amount,
        String currency,
        String outcome,
        OffsetDateTime receivedAt,
        OffsetDateTime processedAt,
        String attemptKey
    ) {}
}
