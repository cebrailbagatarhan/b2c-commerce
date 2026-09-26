package com.harf29.commerce.order;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReconciliationRepository {
    private final JdbcTemplate jdbc;

    public ReconciliationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(long orderId, long paymentAttemptId, String reason) {
        jdbc.update("""
            insert into payment_reconciliation_jobs(
                order_id, payment_attempt_id, reason, status, next_attempt_at
            )
            values (?, ?, ?, 'PENDING', now())
            on conflict (payment_attempt_id, reason) do nothing
            """, orderId, paymentAttemptId, reason);
    }

    public Optional<Job> claimNext(OffsetDateTime now) {
        List<Job> jobs = jdbc.query("""
            with candidate as (
                select id
                from payment_reconciliation_jobs
                where status in ('PENDING', 'RETRY')
                  and next_attempt_at <= ?
                order by next_attempt_at, id
                for update skip locked
                limit 1
            )
            update payment_reconciliation_jobs j
            set status = 'PROCESSING',
                attempts = attempts + 1,
                locked_at = now(),
                updated_at = now()
            from candidate
            where j.id = candidate.id
            returning j.id, j.order_id, j.payment_attempt_id, j.reason, j.status,
                      j.attempts, j.next_attempt_at, j.locked_at, j.last_error,
                      j.created_at, j.updated_at
            """, this::map, now);
        return jobs.stream().findFirst();
    }

    public void retry(long jobId, OffsetDateTime nextAttemptAt, String error, boolean dead) {
        jdbc.update("""
            update payment_reconciliation_jobs
            set status = ?,
                next_attempt_at = ?,
                last_error = ?,
                locked_at = null,
                updated_at = now()
            where id = ?
            """, dead ? "DEAD" : "RETRY", nextAttemptAt, trim(error), jobId);
    }

    public void done(long jobId) {
        jdbc.update("""
            update payment_reconciliation_jobs
            set status = 'DONE',
                locked_at = null,
                last_error = null,
                updated_at = now()
            where id = ?
            """, jobId);
    }

    public Optional<Job> findByAttempt(long attemptId) {
        return jdbc.query("""
            select id, order_id, payment_attempt_id, reason, status, attempts,
                   next_attempt_at, locked_at, last_error, created_at, updated_at
            from payment_reconciliation_jobs
            where payment_attempt_id = ?
            order by id desc
            limit 1
            """, this::map, attemptId).stream().findFirst();
    }

    private Job map(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new Job(
            rs.getLong("id"),
            rs.getLong("order_id"),
            rs.getLong("payment_attempt_id"),
            rs.getString("reason"),
            rs.getString("status"),
            rs.getInt("attempts"),
            rs.getObject("next_attempt_at", OffsetDateTime.class),
            rs.getObject("locked_at", OffsetDateTime.class),
            rs.getString("last_error"),
            rs.getObject("created_at", OffsetDateTime.class),
            rs.getObject("updated_at", OffsetDateTime.class)
        );
    }

    private String trim(String value) {
        if (value == null) return null;
        return value.length() <= 1000 ? value : value.substring(0, 1000);
    }

    public record Job(
        long id,
        long orderId,
        long paymentAttemptId,
        String reason,
        String status,
        int attempts,
        OffsetDateTime nextAttemptAt,
        OffsetDateTime lockedAt,
        String lastError,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
    ) {}
}
