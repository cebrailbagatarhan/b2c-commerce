package com.harf29.commerce.jobs;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DurableJobQueue {
    private final JdbcTemplate jdbc;

    public DurableJobQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long enqueue(
        String jobType,
        String businessKey,
        String payloadJson,
        int maxAttempts,
        Instant availableAt
    ) {
        List<Long> inserted = jdbc.query("""
            insert into durable_jobs(job_type, business_key, payload, max_attempts, available_at)
            values (?, ?, cast(? as jsonb), ?, ?)
            on conflict do nothing
            returning id
            """,
            (rs, rowNum) -> rs.getLong("id"),
            jobType,
            businessKey,
            payloadJson,
            maxAttempts,
            OffsetDateTime.ofInstant(availableAt, java.time.ZoneOffset.UTC)
        );

        if (!inserted.isEmpty()) {
            return inserted.getFirst();
        }

        Long existing = jdbc.queryForObject("""
            select id
            from durable_jobs
            where job_type = ?
              and business_key = ?
              and status in ('READY', 'RUNNING')
            order by id
            limit 1
            """,
            Long.class,
            jobType,
            businessKey
        );

        if (existing == null) {
            throw new IllegalStateException("Failed to enqueue or locate active durable job.");
        }
        return existing;
    }

    /**
     * Recovers jobs whose worker stopped heartbeating. Jobs that already used all attempts are
     * moved to DEAD instead of being retried forever; the rest return to READY.
     *
     * @return number of jobs touched (recovered + declared dead)
     */
    public int recoverStale(String jobType, Duration lockTimeout) {
        int dead = jdbc.update("""
            update durable_jobs
            set status = 'DEAD',
                locked_at = null,
                locked_by = null,
                finished_at = now(),
                updated_at = now(),
                last_error = coalesce(last_error, 'Worker lock expired after final attempt')
            where job_type = ?
              and status = 'RUNNING'
              and attempts >= max_attempts
              and locked_at < now() - (? * interval '1 millisecond')
            """,
            jobType,
            lockTimeout.toMillis()
        );
        int recovered = jdbc.update("""
            update durable_jobs
            set status = 'READY',
                available_at = now(),
                locked_at = null,
                locked_by = null,
                updated_at = now(),
                last_error = coalesce(last_error, 'Recovered stale worker lock')
            where job_type = ?
              and status = 'RUNNING'
              and locked_at < now() - (? * interval '1 millisecond')
            """,
            jobType,
            lockTimeout.toMillis()
        );
        return dead + recovered;
    }

    /**
     * Lease heartbeat. Returns false when this worker no longer owns the job.
     */
    public boolean extendLease(long id, String workerId) {
        return jdbc.update("""
            update durable_jobs
            set locked_at = now(),
                updated_at = now()
            where id = ? and status = 'RUNNING' and locked_by = ?
            """,
            id,
            workerId
        ) == 1;
    }

    public Optional<DurableJob> claimNext(String jobType, String workerId) {
        List<DurableJob> jobs = jdbc.query("""
            with next_job as (
                select id
                from durable_jobs
                where job_type = ?
                  and status = 'READY'
                  and available_at <= now()
                order by available_at, id
                for update skip locked
                limit 1
            )
            update durable_jobs j
            set status = 'RUNNING',
                attempts = j.attempts + 1,
                locked_at = now(),
                locked_by = ?,
                updated_at = now()
            from next_job
            where j.id = next_job.id
            returning j.*
            """,
            (rs, rowNum) -> map(rs),
            jobType,
            workerId
        );
        return jobs.stream().findFirst();
    }

    public void succeed(long id, String workerId) {
        int changed = jdbc.update("""
            update durable_jobs
            set status = 'SUCCEEDED',
                locked_at = null,
                locked_by = null,
                last_error = null,
                finished_at = now(),
                updated_at = now()
            where id = ? and status = 'RUNNING' and locked_by = ?
            """,
            id,
            workerId
        );
        if (changed != 1) {
            throw new IllegalStateException("Durable job success acknowledgement lost ownership.");
        }
    }

    public void fail(DurableJob job, String workerId, Throwable error, Duration backoff) {
        boolean dead = job.attempts() >= job.maxAttempts();
        String message = truncate(error.getMessage());

        int changed;
        if (dead) {
            changed = jdbc.update("""
                update durable_jobs
                set status = 'DEAD',
                    locked_at = null,
                    locked_by = null,
                    last_error = ?,
                    finished_at = now(),
                    updated_at = now()
                where id = ? and status = 'RUNNING' and locked_by = ?
                """,
                message,
                job.id(),
                workerId
            );
        } else {
            changed = jdbc.update("""
                update durable_jobs
                set status = 'READY',
                    available_at = now() + (? * interval '1 millisecond'),
                    locked_at = null,
                    locked_by = null,
                    last_error = ?,
                    updated_at = now()
                where id = ? and status = 'RUNNING' and locked_by = ?
                """,
                backoff.toMillis(),
                message,
                job.id(),
                workerId
            );
        }

        if (changed != 1) {
            throw new IllegalStateException("Durable job failure acknowledgement lost ownership.");
        }
    }

    public Optional<DurableJob> find(long id) {
        return jdbc.query("""
            select *
            from durable_jobs
            where id = ?
            """,
            (rs, rowNum) -> map(rs),
            id
        ).stream().findFirst();
    }

    private static DurableJob map(java.sql.ResultSet rs) throws java.sql.SQLException {
        OffsetDateTime locked = rs.getObject("locked_at", OffsetDateTime.class);
        return new DurableJob(
            rs.getLong("id"),
            rs.getString("job_type"),
            rs.getString("business_key"),
            rs.getString("payload"),
            rs.getString("status"),
            rs.getInt("attempts"),
            rs.getInt("max_attempts"),
            rs.getObject("available_at", OffsetDateTime.class).toInstant(),
            locked == null ? null : locked.toInstant(),
            rs.getString("locked_by"),
            rs.getString("last_error")
        );
    }

    private static String truncate(String message) {
        String value = message == null || message.isBlank() ? "Unknown durable job error" : message;
        return value.length() <= 2000 ? value : value.substring(0, 2000);
    }
}
