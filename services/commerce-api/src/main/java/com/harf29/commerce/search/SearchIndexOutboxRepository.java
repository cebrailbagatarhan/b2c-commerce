package com.harf29.commerce.search;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SearchIndexOutboxRepository {
    private final JdbcTemplate jdbc;

    public SearchIndexOutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void enqueue(long productId) {
        jdbc.update("""
            insert into search_index_outbox(product_id, status, available_at)
            values (?, 'READY', now())
            on conflict do nothing
            """,
            productId
        );
    }

    public int recoverStale(Duration lockTimeout) {
        int dead = jdbc.update("""
            update search_index_outbox
            set status = 'DEAD',
                locked_at = null,
                locked_by = null,
                finished_at = now(),
                updated_at = now(),
                last_error = coalesce(last_error, 'Worker lock expired after final attempt')
            where status = 'RUNNING'
              and attempts >= max_attempts
              and locked_at < now() - (? * interval '1 millisecond')
            """,
            lockTimeout.toMillis()
        );
        int recovered = jdbc.update("""
            update search_index_outbox
            set status = 'READY',
                available_at = now(),
                locked_at = null,
                locked_by = null,
                updated_at = now(),
                last_error = coalesce(last_error, 'Recovered stale search worker lock')
            where status = 'RUNNING'
              and locked_at < now() - (? * interval '1 millisecond')
            """,
            lockTimeout.toMillis()
        );
        return dead + recovered;
    }

    /**
     * Returns a claimed event to READY after a transient engine outage without consuming
     * an attempt, so updates are applied once Elasticsearch is back.
     */
    public void release(SearchIndexOutboxEntry entry, String workerId, Throwable error, Duration backoff) {
        int updated = jdbc.update("""
            update search_index_outbox
            set status = 'READY',
                attempts = greatest(0, attempts - 1),
                available_at = now() + (? * interval '1 millisecond'),
                locked_at = null,
                locked_by = null,
                last_error = ?,
                updated_at = now()
            where id = ? and status = 'RUNNING' and locked_by = ?
            """,
            backoff.toMillis(),
            truncate(error.getMessage()),
            entry.id(),
            workerId
        );
        if (updated != 1) {
            throw new IllegalStateException("Search outbox release lost ownership.");
        }
    }

    public Optional<SearchIndexOutboxEntry> claimNext(String workerId) {
        List<SearchIndexOutboxEntry> rows = jdbc.query("""
            with next_event as (
                select id
                from search_index_outbox
                where status = 'READY'
                  and available_at <= now()
                order by available_at, id
                for update skip locked
                limit 1
            )
            update search_index_outbox e
            set status = 'RUNNING',
                attempts = e.attempts + 1,
                locked_at = now(),
                locked_by = ?,
                updated_at = now()
            from next_event
            where e.id = next_event.id
            returning e.id, e.product_id, e.attempts, e.max_attempts, e.available_at
            """,
            (rs, rowNum) -> new SearchIndexOutboxEntry(
                rs.getLong("id"),
                rs.getLong("product_id"),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                rs.getObject("available_at", OffsetDateTime.class).toInstant()
            ),
            workerId
        );
        return rows.stream().findFirst();
    }

    public void succeed(long id, String workerId) {
        int updated = jdbc.update("""
            update search_index_outbox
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
        if (updated != 1) {
            throw new IllegalStateException("Search outbox success acknowledgement lost ownership.");
        }
    }

    public void fail(
        SearchIndexOutboxEntry entry,
        String workerId,
        Throwable error,
        Duration backoff
    ) {
        boolean dead = entry.attempts() >= entry.maxAttempts();
        String message = truncate(error.getMessage());

        int updated = dead
            ? jdbc.update("""
                update search_index_outbox
                set status = 'DEAD',
                    locked_at = null,
                    locked_by = null,
                    last_error = ?,
                    finished_at = now(),
                    updated_at = now()
                where id = ? and status = 'RUNNING' and locked_by = ?
                """,
                message,
                entry.id(),
                workerId
            )
            : jdbc.update("""
                update search_index_outbox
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
                entry.id(),
                workerId
            );

        if (updated != 1) {
            throw new IllegalStateException("Search outbox failure acknowledgement lost ownership.");
        }
    }

    public long readyCount() {
        Long count = jdbc.queryForObject(
            "select count(*) from search_index_outbox where status = 'READY'",
            Long.class
        );
        return count == null ? 0 : count;
    }

    private static String truncate(String message) {
        String value = message == null || message.isBlank() ? "Unknown search indexing error" : message;
        return value.length() <= 2000 ? value : value.substring(0, 2000);
    }
}
