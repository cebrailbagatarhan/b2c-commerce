package com.harf29.commerce.order;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentAttemptRepository {
    private final JdbcTemplate jdbc;

    public PaymentAttemptRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PaymentAttempt create(
        String attemptKey,
        long orderId,
        BigDecimal amount,
        String currency
    ) {
        return jdbc.queryForObject("""
            insert into payment_attempts(
                attempt_key, order_id, attempt_no, provider, status, amount, currency
            )
            values (?, ?, 1, 'UNASSIGNED', 'CREATED', ?, ?)
            returning id, attempt_key, order_id, attempt_no, provider, provider_attempt_id,
                      status, amount, currency, capture_reference, failure_code,
                      failure_message, created_at, updated_at
            """, this::map, attemptKey, orderId, amount, currency);
    }

    public Optional<PaymentAttempt> findByOrder(long orderId) {
        return jdbc.query("""
            select id, attempt_key, order_id, attempt_no, provider, provider_attempt_id,
                   status, amount, currency, capture_reference, failure_code,
                   failure_message, created_at, updated_at
            from payment_attempts
            where order_id = ?
            order by attempt_no desc
            limit 1
            """, this::map, orderId).stream().findFirst();
    }

    public Optional<PaymentAttempt> findByKey(String attemptKey) {
        return jdbc.query("""
            select id, attempt_key, order_id, attempt_no, provider, provider_attempt_id,
                   status, amount, currency, capture_reference, failure_code,
                   failure_message, created_at, updated_at
            from payment_attempts
            where attempt_key = ?
            """, this::map, attemptKey).stream().findFirst();
    }

    public PaymentAttempt lock(long attemptId) {
        return jdbc.queryForObject("""
            select id, attempt_key, order_id, attempt_no, provider, provider_attempt_id,
                   status, amount, currency, capture_reference, failure_code,
                   failure_message, created_at, updated_at
            from payment_attempts
            where id = ?
            for update
            """, this::map, attemptId);
    }

    public void markCaptured(
        long attemptId,
        String provider,
        String providerAttemptId,
        String captureReference
    ) {
        jdbc.update("""
            update payment_attempts
            set provider = ?,
                provider_attempt_id = coalesce(provider_attempt_id, ?),
                capture_reference = ?,
                status = 'CAPTURED',
                updated_at = now()
            where id = ?
            """, provider, providerAttemptId, captureReference, attemptId);
    }

    public void markLateCaptured(
        long attemptId,
        String provider,
        String providerAttemptId,
        String captureReference
    ) {
        jdbc.update("""
            update payment_attempts
            set provider = ?,
                provider_attempt_id = coalesce(provider_attempt_id, ?),
                capture_reference = ?,
                status = 'LATE_CAPTURED',
                updated_at = now()
            where id = ?
            """, provider, providerAttemptId, captureReference, attemptId);
    }

    public PaymentAttempt createNext(
        String attemptKey,
        long orderId,
        int attemptNo,
        BigDecimal amount,
        String currency
    ) {
        return jdbc.queryForObject("""
            insert into payment_attempts(
                attempt_key, order_id, attempt_no, provider, status, amount, currency
            )
            values (?, ?, ?, 'UNASSIGNED', 'CREATED', ?, ?)
            returning id, attempt_key, order_id, attempt_no, provider, provider_attempt_id,
                      status, amount, currency, capture_reference, failure_code,
                      failure_message, created_at, updated_at
            """, this::map, attemptKey, orderId, attemptNo, amount, currency);
    }

    public void assignSession(long attemptId, String provider, String providerAttemptId) {
        jdbc.update("""
            update payment_attempts
            set provider = ?,
                provider_attempt_id = coalesce(provider_attempt_id, ?),
                status = case when status = 'CREATED' then 'PENDING_PROVIDER' else status end,
                updated_at = now()
            where id = ?
            """, provider, providerAttemptId, attemptId);
    }

    public List<PaymentAttempt> listByOrder(long orderId) {
        return jdbc.query("""
            select id, attempt_key, order_id, attempt_no, provider, provider_attempt_id,
                   status, amount, currency, capture_reference, failure_code,
                   failure_message, created_at, updated_at
            from payment_attempts
            where order_id = ?
            order by attempt_no
            """, this::map, orderId);
    }

    public void markCancelled(long attemptId, String code, String message) {
        jdbc.update("""
            update payment_attempts
            set status = 'CANCELLED',
                failure_code = ?,
                failure_message = ?,
                updated_at = now()
            where id = ?
            """, code, message, attemptId);
    }

    public void markFailed(long attemptId, String code, String message) {
        jdbc.update("""
            update payment_attempts
            set status = 'FAILED',
                failure_code = ?,
                failure_message = ?,
                updated_at = now()
            where id = ?
            """, code, message, attemptId);
    }

    private PaymentAttempt map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new PaymentAttempt(
            rs.getLong("id"),
            rs.getString("attempt_key"),
            rs.getLong("order_id"),
            rs.getInt("attempt_no"),
            rs.getString("provider"),
            rs.getString("provider_attempt_id"),
            rs.getString("status"),
            rs.getBigDecimal("amount"),
            rs.getString("currency"),
            rs.getString("capture_reference"),
            rs.getString("failure_code"),
            rs.getString("failure_message"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    public record PaymentAttempt(
        long id,
        String attemptKey,
        long orderId,
        int attemptNo,
        String provider,
        String providerAttemptId,
        String status,
        BigDecimal amount,
        String currency,
        String captureReference,
        String failureCode,
        String failureMessage,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}
}
