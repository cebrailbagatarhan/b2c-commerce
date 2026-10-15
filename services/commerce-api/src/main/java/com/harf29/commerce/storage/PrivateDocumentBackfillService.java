package com.harf29.commerce.storage;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Copies private documents that still live in a {@code bytea} column to the S3 store. Idempotent and resumable: only
 * rows whose {@code storage_backend} is still {@code database} are visited, a copied row flips to {@code s3} in the
 * same statement that nulls its column, and that statement only runs after the object has been read back and its
 * size and SHA-256 match the database bytes. A crash between put and update just repeats the (same-key) put.
 */
public class PrivateDocumentBackfillService {
    private static final Logger log = LoggerFactory.getLogger(PrivateDocumentBackfillService.class);

    private final JdbcTemplate jdbc;
    private final PrivateDocumentStore s3;
    private final StaffAuditRepository audit;

    public PrivateDocumentBackfillService(JdbcTemplate jdbc, PrivateDocumentStore s3, StaffAuditRepository audit) {
        if (s3 == null || !S3PrivateDocumentStore.BACKEND.equals(s3.backend())) {
            throw new IllegalArgumentException("The backfill needs the s3 private document store.");
        }
        this.jdbc = jdbc;
        this.s3 = s3;
        this.audit = audit;
    }

    public record Counts(int candidates, int copied, int failed) {}

    public record Result(boolean dryRun, Map<String, Counts> byKind) {
        public int copied() { return byKind.values().stream().mapToInt(Counts::copied).sum(); }
        public int failed() { return byKind.values().stream().mapToInt(Counts::failed).sum(); }
        public int candidates() { return byKind.values().stream().mapToInt(Counts::candidates).sum(); }
    }

    private record Source(
        String kind, String idSql, String bytesSql, String flipSql
    ) {}

    // Each source: candidate ids; (key, content type, bytes) of one row; guarded flip (id, sha256).
    private static final List<Source> SOURCES = List.of(
        new Source("invoice_document_files",
            "select id from invoice_document_files where storage_backend = 'database' and content is not null and id > ? order by id limit ?",
            "select storage_key, content_type, content from invoice_document_files where id = ? and storage_backend = 'database' and content is not null",
            "update invoice_document_files set storage_backend = 's3', content = null where id = ? and storage_backend = 'database' "
                + "and content is not null and encode(sha256(content), 'hex') = ?"),
        new Source("carrier_shipments.label",
            "select id from carrier_shipments where label_storage_backend = 'database' and label_content is not null and id > ? order by id limit ?",
            "select label_storage_key, case label_format when 'PDF' then 'application/pdf' else 'application/octet-stream' end, label_content "
                + "from carrier_shipments where id = ? and label_storage_backend = 'database' and label_content is not null",
            "update carrier_shipments set label_storage_backend = 's3', label_content = null where id = ? "
                + "and label_storage_backend = 'database' and label_content is not null and encode(sha256(label_content), 'hex') = ?"),
        new Source("catalog_export_files",
            "select job_id from catalog_export_files where storage_backend = 'database' and content is not null and job_id > ? order by job_id limit ?",
            "select f.storage_key, coalesce(j.content_type, 'application/octet-stream'), f.content from catalog_export_files f "
                + "left join catalog_export_jobs j on j.id = f.job_id where f.job_id = ? and f.storage_backend = 'database' and f.content is not null",
            "update catalog_export_files set storage_backend = 's3', content = null where job_id = ? "
                + "and storage_backend = 'database' and content is not null and encode(sha256(content), 'hex') = ?")
    );

    public Result run(boolean dryRun, int batchSize, int maxRows) {
        int batch = Math.max(1, Math.min(batchSize, 1000));
        Map<String, Counts> byKind = new LinkedHashMap<>();
        int remaining = maxRows <= 0 ? Integer.MAX_VALUE : maxRows;
        for (Source source : SOURCES) {
            int candidates = 0;
            int copied = 0;
            int failed = 0;
            long lastId = 0;
            while (remaining > 0) {
                List<Long> ids = jdbc.query(source.idSql(), (rs, n) -> rs.getLong(1), lastId, Math.min(batch, remaining));
                if (ids.isEmpty()) break;
                for (long id : ids) {
                    lastId = id;
                    candidates++;
                    remaining--;
                    if (dryRun) continue;
                    try {
                        if (copyOne(source, id)) copied++;
                    } catch (RuntimeException e) {
                        failed++;
                        log.warn("Özel belge S3'e kopyalanamadı: tür={} id={} ({})", source.kind(), id, e.getClass().getSimpleName());
                    }
                }
            }
            byKind.put(source.kind(), new Counts(candidates, copied, failed));
        }
        Result result = new Result(dryRun, byKind);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("dryRun", dryRun);
        metadata.put("candidates", result.candidates());
        metadata.put("copied", result.copied());
        metadata.put("failed", result.failed());
        byKind.forEach((kind, c) -> metadata.put(kind, c.candidates() + "/" + c.copied() + "/" + c.failed()));
        audit.record(null, "PRIVATE_DOCUMENT_BACKFILL", "STORAGE", "private-documents", metadata);
        log.info("Özel belge S3 aktarımı bitti: dryRun={} aday={} kopyalanan={} hatalı={}",
            dryRun, result.candidates(), result.copied(), result.failed());
        return result;
    }

    private boolean copyOne(Source source, long id) {
        record Row(String key, String contentType, byte[] content) {}
        List<Row> rows = jdbc.query(source.bytesSql(), (rs, n) -> new Row(rs.getString(1), rs.getString(2), rs.getBytes(3)), id);
        if (rows.isEmpty()) return false; // changed meanwhile (cancelled, expired, already moved)
        Row row = rows.get(0);
        String expected = sha256(row.content());
        s3.put(row.key(), row.contentType(), row.content());
        byte[] back = s3.get(row.key()).orElseThrow(() -> new IllegalStateException("object missing after put"));
        if (back.length != row.content().length || !expected.equals(sha256(back)) || !Arrays.equals(back, row.content())) {
            throw new IllegalStateException("verification failed");
        }
        // The column is only nulled by this guarded update; if the bytes changed after we read them it matches nothing.
        return jdbc.update(source.flipSql(), id, expected) == 1;
    }

    static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
