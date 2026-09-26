package com.harf29.commerce.catalog.sync;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CatalogSyncRunRepository {
    private final JdbcTemplate jdbc;

    public CatalogSyncRunRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long start(String source, CatalogSyncMode mode, String startingWatermark) {
        Long id = jdbc.queryForObject("""
            insert into catalog_sync_runs(source, mode, status, watermark, started_at)
            values (?, ?, 'RUNNING', ?, now())
            returning id
            """,
            Long.class,
            source,
            mode.name(),
            startingWatermark
        );
        if (id == null) {
            throw new CatalogSyncException("Database did not return a sync run id.");
        }
        return id;
    }

    public Optional<String> lastSuccessfulWatermark(String source) {
        List<String> rows = jdbc.query("""
            select watermark
            from catalog_sync_runs
            where source = ?
              and status = 'SUCCEEDED'
              and watermark is not null
            order by id desc
            limit 1
            """,
            (rs, rowNum) -> rs.getString("watermark"),
            source
        );
        return rows.stream().findFirst();
    }

    public List<SyncRunRow> recent(int limit) {
        int safe = Math.max(1, Math.min(limit, 100));
        return jdbc.query("""
            select id, source, mode, status, watermark, seen_count, created_count,
                   updated_count, unchanged_count, stale_count, failed_count,
                   started_at, finished_at, error_message
            from catalog_sync_runs
            order by id desc
            limit ?
            """,
            (rs, rowNum) -> new SyncRunRow(
                rs.getLong("id"),
                rs.getString("source"),
                rs.getString("mode"),
                rs.getString("status"),
                rs.getString("watermark"),
                rs.getInt("seen_count"),
                rs.getInt("created_count"),
                rs.getInt("updated_count"),
                rs.getInt("unchanged_count"),
                rs.getInt("stale_count"),
                rs.getInt("failed_count"),
                rs.getObject("started_at", java.time.OffsetDateTime.class),
                rs.getObject("finished_at", java.time.OffsetDateTime.class),
                rs.getString("error_message")
            ),
            safe
        );
    }

    public void succeed(long runId, CatalogSyncCounters counters, String watermark) {
        jdbc.update("""
            update catalog_sync_runs
            set status = 'SUCCEEDED',
                watermark = ?,
                seen_count = ?,
                created_count = ?,
                updated_count = ?,
                unchanged_count = ?,
                stale_count = ?,
                failed_count = ?,
                finished_at = now(),
                error_message = null
            where id = ?
            """,
            watermark,
            counters.seen(),
            counters.created(),
            counters.updated(),
            counters.unchanged(),
            counters.stale(),
            counters.failed(),
            runId
        );
    }

    public void fail(long runId, CatalogSyncCounters counters, Throwable error) {
        jdbc.update("""
            update catalog_sync_runs
            set status = 'FAILED',
                seen_count = ?,
                created_count = ?,
                updated_count = ?,
                unchanged_count = ?,
                stale_count = ?,
                failed_count = ?,
                finished_at = now(),
                error_message = ?
            where id = ?
            """,
            counters.seen(),
            counters.created(),
            counters.updated(),
            counters.unchanged(),
            counters.stale(),
            Math.max(1, counters.failed()),
            truncate(error.getMessage()),
            runId
        );
    }

    public void recordError(long runId, String entityType, String externalId, Throwable error) {
        jdbc.update("""
            insert into catalog_sync_records(
                sync_run_id, entity_type, external_id, operation, error_message, processed_at
            )
            values (?, ?, ?, 'ERROR', ?, now())
            on conflict (sync_run_id, entity_type, external_id)
            do update set operation = 'ERROR', error_message = excluded.error_message, processed_at = now()
            """,
            runId,
            entityType,
            externalId,
            truncate(error.getMessage())
        );
    }

    public record SyncRunRow(
        long id,
        String source,
        String mode,
        String status,
        String watermark,
        int seenCount,
        int createdCount,
        int updatedCount,
        int unchangedCount,
        int staleCount,
        int failedCount,
        java.time.OffsetDateTime startedAt,
        java.time.OffsetDateTime finishedAt,
        String errorMessage
    ) {}

    private static String truncate(String message) {
        String value = message == null || message.isBlank() ? "Unknown catalog sync error" : message;
        return value.length() <= 2000 ? value : value.substring(0, 2000);
    }
}
