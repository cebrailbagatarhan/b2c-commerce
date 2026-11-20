package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.ExportPlan;
import com.harf29.commerce.catalog.admin.SpreadsheetWriters.TableWriter;
import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.storage.PrivateDocumentKeys;
import com.harf29.commerce.storage.PrivateDocumentStore;
import com.harf29.commerce.storage.PrivateDocumentStores;
import com.harf29.commerce.staff.StaffPrincipal;
import java.io.BufferedOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Background SKU export (6. tur). A request is a durable row in {@code catalog_export_jobs}; a worker claims it
 * with a lease ({@code FOR UPDATE SKIP LOCKED}, like the invoice and order-export jobs), streams the filtered
 * catalog from one database snapshot into a temporary file with a hard size cap, and stores the finished file in
 * {@code catalog_export_files}. The admin polls the job and downloads the file until it expires.
 *
 * <p>Rules: only ADMIN/MANAGEMENT/CONTENT may request; only the requester (or an ADMIN) sees or downloads a job;
 * every download is audited as {@code CATALOG_SKU_EXPORT} (mode ASYNC); the writers neutralise spreadsheet
 * formulas exactly as in the synchronous export; expired files are never served and are deleted by the worker.
 */
@Service
public class CatalogExportJobService {
    private static final Logger log = LoggerFactory.getLogger(CatalogExportJobService.class);
    static final int MAX_ACTIVE_PER_STAFF = 2;
    static final int MAX_ATTEMPTS = 3;
    private static final int PROGRESS_EVERY = 2000;

    private final JdbcTemplate jdbc;
    private final AdminCatalogSkuService skus;
    private final StaffAuditRepository audit;
    private final ObjectMapper json;
    private final PrivateDocumentStores stores;
    private final long maxFileBytes;
    private final int retentionHours;
    private final int leaseSeconds;
    /** Self reference through the proxy, so the REQUIRES_NEW / transactional helpers really start transactions. */
    private final CatalogExportJobService self;

    public CatalogExportJobService(
        JdbcTemplate jdbc,
        AdminCatalogSkuService skus,
        StaffAuditRepository audit,
        ObjectMapper json,
        @Value("${catalog.export.async.max-file-bytes:52428800}") long maxFileBytes,
        @Value("${catalog.export.async.retention-hours:24}") int retentionHours,
        @Value("${catalog.export.async.lease-seconds:120}") int leaseSeconds,
        @Lazy CatalogExportJobService self,
        PrivateDocumentStores stores
    ) {
        this.stores = stores;
        this.jdbc = jdbc;
        this.skus = skus;
        this.audit = audit;
        this.json = json;
        this.maxFileBytes = Math.max(1024, maxFileBytes);
        this.retentionHours = Math.max(1, retentionHours);
        this.leaseSeconds = Math.max(10, leaseSeconds);
        this.self = self;
    }

    // ---- views -------------------------------------------------------------------------------

    public record Filters(String q, String source, String publication, String category, String quality) {}

    public record JobView(
        String id, String status, String format, Long totalRows, long processedRows, int progressPercent,
        String fileName, Long fileSize, String error, OffsetDateTime createdAt, OffsetDateTime finishedAt,
        OffsetDateTime expiresAt, boolean downloadable, boolean mine
    ) {}

    public record Download(String fileName, String contentType, byte[] content) {}

    record Claimed(long id, UUID key, Long staffId, String format, Filters filters, int attempts, String workerId) {}

    static final class LeaseLostException extends RuntimeException {
        LeaseLostException() { super("lease lost"); }
    }

    static final class PermanentExportFailure extends RuntimeException {
        PermanentExportFailure(String message) { super(message); }
    }

    private static final String SELECT = """
        select j.job_key, j.status, j.format, j.total_rows, j.processed_rows, j.file_name, j.file_size,
               j.error_message, j.created_at, j.finished_at, j.expires_at, j.staff_account_id,
               (j.status = 'DONE' and j.expires_at > now()) as downloadable,
               (j.status = 'DONE' and j.expires_at <= now()) as lapsed
        from catalog_export_jobs j
        """;

    private JobView map(java.sql.ResultSet rs, StaffPrincipal staff) throws java.sql.SQLException {
        String status = rs.getBoolean("lapsed") ? "EXPIRED" : rs.getString("status");
        Long total = (Long) rs.getObject("total_rows");
        long processed = rs.getLong("processed_rows");
        int percent = "DONE".equals(status) ? 100
            : total == null || total <= 0 ? 0 : (int) Math.min(99, processed * 100 / total);
        Long ownerId = (Long) rs.getObject("staff_account_id");
        return new JobView(rs.getObject("job_key").toString(), status, rs.getString("format"), total, processed, percent,
            rs.getString("file_name"), (Long) rs.getObject("file_size"), rs.getString("error_message"),
            rs.getObject("created_at", OffsetDateTime.class), rs.getObject("finished_at", OffsetDateTime.class),
            rs.getObject("expires_at", OffsetDateTime.class), rs.getBoolean("downloadable"),
            ownerId != null && ownerId == staff.staffId());
    }

    // ---- request side ------------------------------------------------------------------------

    /**
     * Queues a job. The filters are validated and the row limit checked now (422 before anything is stored). An
     * identical active request of the same person returns the existing job instead of a duplicate; at most
     * {@value #MAX_ACTIVE_PER_STAFF} jobs per person may be active at once.
     */
    @Transactional
    public JobView request(StaffPrincipal staff, String format, Filters f) {
        if (!"csv".equals(format) && !"xlsx".equals(format)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz dosya biçimi.");
        }
        ExportPlan plan = skus.plan(f.q(), f.source(), f.publication(), f.category(), f.quality());
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> { }, "catalog_export_request:" + staff.staffId());
        Map<String, Object> filters = AdminCatalogSkuService.filtersMetadata(f.q(), f.source(), f.publication(), f.category(), f.quality());
        String filterJson = json.writeValueAsString(filters);
        List<Map<String, Object>> active = jdbc.queryForList("""
            select job_key, format, filters::text as filters from catalog_export_jobs
            where staff_account_id = ? and status in ('PENDING', 'IN_PROGRESS')
            """, staff.staffId());
        for (Map<String, Object> row : active) {
            if (format.equals(row.get("format")) && json.readTree((String) row.get("filters")).equals(json.readTree(filterJson))) {
                return get(staff, (UUID) row.get("job_key"));
            }
        }
        if (active.size() >= MAX_ACTIVE_PER_STAFF) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Devam eden " + MAX_ACTIVE_PER_STAFF + " dışa aktarmanız var. Biri bitince yenisini başlatabilirsiniz.");
        }
        UUID key = jdbc.queryForObject("""
            insert into catalog_export_jobs(staff_account_id, format, filters, total_rows)
            values (?, ?, ?::jsonb, ?) returning job_key
            """, UUID.class, staff.staffId(), format, filterJson, plan.rows());
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("jobId", key.toString());
        metadata.put("format", format);
        metadata.put("rows", plan.rows());
        metadata.put("filters", filters);
        audit.record(staff.staffId(), "CATALOG_SKU_EXPORT_JOB_REQUEST", "CATALOG", key.toString(), metadata);
        return get(staff, key);
    }

    @Transactional(readOnly = true)
    public List<JobView> recent(StaffPrincipal staff) {
        boolean admin = staff.roles().contains("ADMIN");
        return jdbc.query(SELECT + (admin ? "" : " where j.staff_account_id = ?") + " order by j.id desc limit 10",
            (rs, n) -> map(rs, staff), admin ? new Object[0] : new Object[] {staff.staffId()});
    }

    @Transactional(readOnly = true)
    public JobView get(StaffPrincipal staff, UUID key) {
        return jdbc.query(SELECT + " where j.job_key = ?", (rs, n) -> map(rs, staff), key).stream()
            .filter(view -> view.mine() || staff.roles().contains("ADMIN"))
            .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dışa aktarma işi bulunamadı."));
    }

    @Transactional
    public Download download(StaffPrincipal staff, UUID key) {
        JobView view = get(staff, key);
        if ("EXPIRED".equals(view.status())) {
            throw new ResponseStatusException(HttpStatus.GONE, "Dosyanın saklama süresi doldu; dışa aktarmayı yeniden başlatın.");
        }
        if (!view.downloadable()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "FAILED".equals(view.status()) ? "Bu dışa aktarma tamamlanamadı; dosya yok." : "Dosya henüz hazır değil.");
        }
        record Stored(byte[] content, String backend, String storageKey) {}
        Stored stored = jdbc.queryForObject("""
            select f.content, f.storage_backend, f.storage_key from catalog_export_files f join catalog_export_jobs j on j.id = f.job_id
            where j.job_key = ? and j.status = 'DONE' and j.expires_at > now()
            """, (rs, n) -> new Stored(rs.getBytes(1), rs.getString(2), rs.getString(3)), key);
        byte[] content = stored.content() != null ? stored.content()
            : stores.forBackend(stored.backend()).get(stored.storageKey())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.GONE, "Dosya depoda bulunamadı; dışa aktarmayı yeniden başlatın."));
        jdbc.update("update catalog_export_jobs set download_count = download_count + 1, updated_at = now() where job_key = ?", key);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("mode", "ASYNC");
        metadata.put("jobId", key.toString());
        metadata.put("format", view.format());
        metadata.put("rows", view.totalRows());
        metadata.put("bytes", view.fileSize());
        audit.record(staff.staffId(), "CATALOG_SKU_EXPORT", "CATALOG", "skus", metadata);
        boolean xlsx = "xlsx".equals(view.format());
        return new Download(view.fileName(), SkuExportFormat.contentType(xlsx), content);
    }

    // ---- worker side -------------------------------------------------------------------------

    @Transactional
    public Optional<Claimed> claim(String workerId) {
        List<Claimed> rows = jdbc.query("""
            with c as materialized (
                select id from catalog_export_jobs
                where (status = 'PENDING' and next_attempt_at <= now())
                   or (status = 'IN_PROGRESS' and lease_expires_at < now())
                order by next_attempt_at, id
                for update skip locked
                limit 1
            )
            update catalog_export_jobs j
            set status = 'IN_PROGRESS', attempts = j.attempts + 1, locked_at = now(), locked_by = ?,
                lease_expires_at = now() + make_interval(secs => ?), started_at = coalesce(j.started_at, now()),
                updated_at = now()
            from c
            where j.id = c.id
            returning j.id, j.job_key, j.staff_account_id, j.format, j.filters::text as filters, j.attempts
            """, (rs, n) -> {
                JsonNode f = json.readTree(rs.getString("filters"));
                return new Claimed(rs.getLong("id"), (UUID) rs.getObject("job_key"), (Long) rs.getObject("staff_account_id"),
                    rs.getString("format"),
                    new Filters(f.path("q").asString(""), f.path("source").asString("ALL"), f.path("publication").asString("ALL"),
                        f.path("category").asString(""), f.path("quality").asString("ALL")),
                    rs.getInt("attempts"), workerId);
            }, workerId, (double) leaseSeconds);
        if (rows.isEmpty()) return Optional.empty();
        Claimed claimed = rows.getFirst();
        if (claimed.attempts() > MAX_ATTEMPTS) {
            jdbc.update("""
                update catalog_export_jobs set status = 'FAILED', locked_at = null, locked_by = null, lease_expires_at = null,
                    finished_at = now(), error_message = 'Dosya hazırlanamadı: işçi yarıda kesildi.', updated_at = now()
                where id = ? and locked_by = ? and status = 'IN_PROGRESS'
                """, claimed.id(), workerId);
            return Optional.empty();
        }
        return Optional.of(claimed);
    }

    /** Builds the file for one claimed job. Never throws: every outcome is recorded on the job. */
    public void process(Claimed job) {
        Path file = null;
        try {
            ExportPlan plan = skus.plan(job.filters().q(), job.filters().source(), job.filters().publication(),
                job.filters().category(), job.filters().quality());
            self.progress(job, 0, plan.rows());
            file = Files.createTempFile("catalog-export-", ".tmp");
            boolean xlsx = "xlsx".equals(job.format());
            long written;
            try (OutputStream raw = new CappedOutputStream(new BufferedOutputStream(Files.newOutputStream(file), 1 << 16), maxFileBytes);
                 TableWriter writer = SkuExportFormat.writer(raw, xlsx)) {
                writer.header(SkuExportFormat.HEADERS);
                long[] count = {0};
                skus.stream(plan, row -> {
                    try {
                        writer.row(SkuExportFormat.cells(row));
                    } catch (IOException exception) {
                        throw new UncheckedIOException(exception);
                    }
                    if (++count[0] % PROGRESS_EVERY == 0) self.progress(job, count[0], null);
                });
                written = count[0];
            }
            self.finish(job, file, written, SkuExportFormat.fileName(xlsx), SkuExportFormat.contentType(xlsx));
        } catch (LeaseLostException lost) {
            log.warn("Katalog dışa aktarma işi {} kiralamasını kaybetti; başka işçi devralacak.", job.key());
        } catch (UncheckedIOException wrapped) {
            handleFailure(job, wrapped.getCause());
        } catch (RuntimeException | IOException failure) {
            handleFailure(job, failure);
        } finally {
            if (file != null) {
                try { Files.deleteIfExists(file); } catch (IOException ignored) { /* temp dir cleanup is best effort */ }
            }
        }
    }

    private void handleFailure(Claimed job, Throwable failure) {
        if (failure instanceof FileTooLargeException) {
            self.fail(job, "Dosya " + (maxFileBytes / (1024 * 1024)) + " MB sınırını aştı. Filtreleri daraltın veya CSV yerine XLSX seçin.", true);
        } else if (failure instanceof ResponseStatusException status) {
            self.fail(job, status.getReason() == null ? "Dışa aktarma reddedildi." : status.getReason(), true);
        } else if (failure instanceof PermanentExportFailure permanent) {
            self.fail(job, permanent.getMessage(), true);
        } else {
            log.warn("Katalog dışa aktarma işi {} başarısız: {}", job.key(), failure.getClass().getSimpleName());
            self.fail(job, "Dosya hazırlanamadı; birazdan yeniden denenecek.", false);
        }
    }

    /** Lease heartbeat and progress; own transaction so it also works while the export snapshot is open. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void progress(Claimed job, long processed, Long total) {
        int updated = jdbc.update("""
            update catalog_export_jobs
            set processed_rows = ?, total_rows = coalesce(?, total_rows), locked_at = now(),
                lease_expires_at = now() + make_interval(secs => ?), updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, processed, total, (double) leaseSeconds, job.id(), job.workerId());
        if (updated != 1) throw new LeaseLostException();
    }

    @Transactional
    public void finish(Claimed job, Path file, long rows, String fileName, String contentType) throws IOException {
        long size = Files.size(file);
        String objectKey = PrivateDocumentKeys.catalogExport(job.id());
        PrivateDocumentStore store = stores.active();
        boolean inline = stores.activeIsInline();
        try (InputStream in = Files.newInputStream(file)) {
            if (!inline) store.put(objectKey, contentType, in, size); // object first, row second
        }
        try (InputStream in = Files.newInputStream(file)) {
            jdbc.update("""
                insert into catalog_export_files(job_id, content, storage_backend, storage_key) values (?, ?, ?, ?)
                on conflict (job_id) do update set content = excluded.content,
                    storage_backend = excluded.storage_backend, storage_key = excluded.storage_key
                """, ps -> {
                    ps.setLong(1, job.id());
                    if (inline) ps.setBinaryStream(2, in, size); else ps.setNull(2, java.sql.Types.BINARY);
                    ps.setString(3, store.backend());
                    ps.setString(4, objectKey);
                });
        }
        int updated = jdbc.update("""
            update catalog_export_jobs
            set status = 'DONE', file_name = ?, content_type = ?, file_size = ?, processed_rows = ?, total_rows = ?,
                finished_at = now(), expires_at = now() + make_interval(hours => ?), error_message = null,
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, fileName, contentType, size, rows, rows, retentionHours, job.id(), job.workerId());
        if (updated != 1) {
            if (!inline) deleteQuietly(store, objectKey);
            throw new LeaseLostException(); // rolls the file insert back
        }
    }

    private static void deleteQuietly(PrivateDocumentStore store, String key) {
        try {
            store.delete(key);
        } catch (RuntimeException e) {
            log.warn("Dışa aktarma dosyası depodan silinemedi ({}).", e.getClass().getSimpleName());
        }
    }

    @Transactional
    public void fail(Claimed job, String message, boolean permanent) {
        boolean dead = permanent || job.attempts() >= MAX_ATTEMPTS;
        String text = message.length() > 480 ? message.substring(0, 480) : message;
        jdbc.update("""
            update catalog_export_jobs
            set status = ?, error_message = ?, finished_at = case when ? then now() else finished_at end,
                next_attempt_at = now() + make_interval(secs => ?),
                locked_at = null, locked_by = null, lease_expires_at = null, updated_at = now()
            where id = ? and status = 'IN_PROGRESS' and locked_by = ?
            """, dead ? "FAILED" : "PENDING", text, dead, 30.0 * Math.max(1, job.attempts()), job.id(), job.workerId());
    }

    /** Expires finished files past their retention, frees their bytes and forgets old job rows after 30 days. */
    @Transactional
    public int cleanup() {
        int expired = jdbc.update("update catalog_export_jobs set status = 'EXPIRED', updated_at = now() where status = 'DONE' and expires_at <= now()");
        // The object goes first and the row only after a successful delete, so a failing bucket is retried on the
        // next run instead of leaking the file.
        record Doomed(long jobId, String backend, String storageKey) {}
        List<Doomed> doomed = jdbc.query("""
            select f.job_id, f.storage_backend, f.storage_key from catalog_export_files f
            join catalog_export_jobs j on j.id = f.job_id where j.status in ('EXPIRED', 'FAILED')
            """, (rs, n) -> new Doomed(rs.getLong(1), rs.getString(2), rs.getString(3)));
        for (Doomed d : doomed) {
            try {
                if (!"database".equals(d.backend())) stores.forBackend(d.backend()).delete(d.storageKey());
                jdbc.update("delete from catalog_export_files where job_id = ?", d.jobId());
            } catch (RuntimeException e) {
                log.warn("Dışa aktarma dosyası silinemedi, sonraki temizlikte yeniden denenecek ({}).", e.getClass().getSimpleName());
            }
        }
        jdbc.update("""
            delete from catalog_export_jobs
            where status in ('EXPIRED', 'FAILED') and coalesce(finished_at, created_at) < now() - interval '30 days'
              and not exists (select 1 from catalog_export_files f where f.job_id = catalog_export_jobs.id)
            """);
        return expired;
    }

    static final class FileTooLargeException extends IOException {
        FileTooLargeException() { super("export file too large"); }
    }

    /** Fails the write as soon as the output would pass the cap, so an oversized file is never completed. */
    private static final class CappedOutputStream extends FilterOutputStream {
        private final long cap;
        private long written;

        CappedOutputStream(OutputStream out, long cap) {
            super(out);
            this.cap = cap;
        }

        @Override public void write(int b) throws IOException {
            if (++written > cap) throw new FileTooLargeException();
            out.write(b);
        }

        @Override public void write(byte[] b, int off, int len) throws IOException {
            written += len;
            if (written > cap) throw new FileTooLargeException();
            out.write(b, off, len);
        }
    }
}
