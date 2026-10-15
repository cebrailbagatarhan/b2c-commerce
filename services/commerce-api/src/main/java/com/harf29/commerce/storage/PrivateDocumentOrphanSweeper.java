package com.harf29.commerce.storage;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Deletes objects in the private bucket that no row references any more (a row removed by a cascade, a failed
 * after-commit delete, a crash between put and insert). An object is only deleted when it is older than the grace
 * period and none of the three tables points at its key; keys that do not look like ours are never listed. A row
 * with {@code storage_backend = 'database'} still counts as a reference, so an object the backfill has written but
 * not yet flipped is kept. The audit record carries counts only.
 */
public class PrivateDocumentOrphanSweeper {
    private static final Logger log = LoggerFactory.getLogger(PrivateDocumentOrphanSweeper.class);

    private final JdbcTemplate jdbc;
    private final PrivateDocumentStore s3;
    private final StaffAuditRepository audit;

    public PrivateDocumentOrphanSweeper(JdbcTemplate jdbc, PrivateDocumentStore s3, StaffAuditRepository audit) {
        if (s3 == null || !S3PrivateDocumentStore.BACKEND.equals(s3.backend())) {
            throw new IllegalArgumentException("The sweeper needs the s3 private document store.");
        }
        this.jdbc = jdbc;
        this.s3 = s3;
        this.audit = audit;
    }

    public record Result(boolean dryRun, int scanned, int referenced, int tooYoung, int orphans, int deleted, int failed,
                         boolean capped) {}

    public Result run(boolean dryRun, Duration grace, int pageSize, int maxDeletes) {
        Instant cutoff = Instant.now().minus(grace);
        int cap = maxDeletes <= 0 ? Integer.MAX_VALUE : maxDeletes;
        int scanned = 0;
        int referenced = 0;
        int tooYoung = 0;
        int orphans = 0;
        int deleted = 0;
        int failed = 0;
        boolean capped = false;
        String token = null;
        do {
            PrivateDocumentStore.ListPage page = s3.list(token, pageSize);
            token = page.nextToken();
            scanned += page.objects().size();
            Set<String> live = referencedKeys(page.objects().stream().map(PrivateDocumentStore.StoredObject::key).toList());
            for (PrivateDocumentStore.StoredObject object : page.objects()) {
                if (live.contains(object.key())) {
                    referenced++;
                } else if (object.lastModified() == null || object.lastModified().isAfter(cutoff)) {
                    tooYoung++;
                } else {
                    orphans++;
                    if (dryRun) continue;
                    if (deleted + failed >= cap) {
                        capped = true;
                        continue;
                    }
                    try {
                        s3.delete(object.key());
                        deleted++;
                    } catch (RuntimeException e) {
                        failed++;
                        log.warn("Sahipsiz özel belge silinemedi, sonraki turda yeniden denenecek ({}).", e.getClass().getSimpleName());
                    }
                }
            }
        } while (token != null && !capped);

        Result result = new Result(dryRun, scanned, referenced, tooYoung, orphans, deleted, failed, capped);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("dryRun", dryRun);
        metadata.put("graceHours", grace.toHours());
        metadata.put("scanned", scanned);
        metadata.put("referenced", referenced);
        metadata.put("tooYoung", tooYoung);
        metadata.put("orphans", orphans);
        metadata.put("deleted", deleted);
        metadata.put("failed", failed);
        metadata.put("capped", capped);
        audit.record(null, "PRIVATE_DOCUMENT_ORPHAN_SWEEP", "STORAGE", "private-documents", metadata);
        log.info("Özel belge sahipsiz nesne taraması bitti: dryRun={} taranan={} sahipsiz={} silinen={} hatalı={}",
            dryRun, scanned, orphans, deleted, failed);
        return result;
    }

    private Set<String> referencedKeys(List<String> keys) {
        if (keys.isEmpty()) return Set.of();
        String[] array = keys.toArray(new String[0]);
        return new HashSet<>(jdbc.query("""
            select storage_key from invoice_document_files where storage_key = any(?)
            union select label_storage_key from carrier_shipments where label_storage_key = any(?)
            union select storage_key from catalog_export_files where storage_key = any(?)
            """, (rs, n) -> rs.getString(1), array, array, array));
    }
}
