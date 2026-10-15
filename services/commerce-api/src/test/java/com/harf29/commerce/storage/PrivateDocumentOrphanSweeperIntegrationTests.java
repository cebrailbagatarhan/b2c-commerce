package com.harf29.commerce.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/** 8. tur: orphan sweeper and after-commit object deletion against the in-process S3 double. */
@SpringBootTest
@Testcontainers
class PrivateDocumentOrphanSweeperIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final InMemoryS3 S3 = new InMemoryS3();
    static final String BUCKET = "private-test/";
    static final String PREFIX = "private/";

    @TestConfiguration
    static class S3Config {
        @Bean
        S3PrivateDocumentStore s3PrivateDocumentStore() {
            return new S3PrivateDocumentStore(S3.client, "private-test", PREFIX, ServerSideEncryption.AES256, null);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("private-documents.backend", () -> "s3");
        registry.add("notification.worker-enabled", () -> "false");
        registry.add("catalog.export.async.worker-enabled", () -> "false");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired PrivateDocumentStores stores;
    @Autowired StaffAuditRepository audit;
    @Autowired PlatformTransactionManager transactionManager;

    @BeforeEach
    void reset() {
        S3.objects.clear();
        S3.modified.clear();
        S3.failDeletes.clear();
        jdbc.update("delete from catalog_export_jobs");
        jdbc.update("delete from staff_audit_events where action = 'PRIVATE_DOCUMENT_ORPHAN_SWEEP'");
    }

    private PrivateDocumentOrphanSweeper sweeper() {
        return new PrivateDocumentOrphanSweeper(jdbc, stores.s3IfConfigured().orElseThrow(), audit);
    }

    private void putObject(String key, Instant modified) {
        stores.s3IfConfigured().orElseThrow().put(key, "application/octet-stream", new byte[] {1, 2, 3});
        S3.modified.put(BUCKET + PREFIX + key, modified);
    }

    private long exportJobWithFile(String key) {
        long id = jdbc.queryForObject("""
            insert into catalog_export_jobs(format, filters, status) values ('csv', '{}'::jsonb, 'PENDING') returning id
            """, Long.class);
        jdbc.update("insert into catalog_export_files(job_id, content, storage_backend, storage_key) values (?, null, 's3', ?)",
            id, key);
        return id;
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    @Test
    void sweepsOnlyOldUnreferencedObjectsAcrossPagesAndAuditsCountsOnly() {
        Instant old = Instant.now().minus(Duration.ofDays(3));
        long job = exportJobWithFile("catalog-export/1");
        // make the referenced key match the row we inserted
        jdbc.update("update catalog_export_files set storage_key = ? where job_id = ?", "catalog-export/" + job, job);
        putObject("catalog-export/" + job, old);                         // referenced, old: kept
        for (int i = 100; i < 105; i++) putObject("invoice/" + i + "/PDF", old);   // orphans, spread over pages
        putObject("carrier-label/900", old);                             // orphan
        putObject("carrier-label/901", Instant.now().minusSeconds(60));  // orphan but inside the grace period
        S3.client.putObject(
            software.amazon.awssdk.services.s3.model.PutObjectRequest.builder().bucket("private-test").key(PREFIX + "notes.txt").build(),
            software.amazon.awssdk.core.sync.RequestBody.fromBytes(new byte[] {9}));
        S3.modified.put(BUCKET + PREFIX + "notes.txt", old);              // foreign object: never listed, never deleted

        var dry = sweeper().run(true, Duration.ofHours(24), 2, 1000);
        assertThat(dry.dryRun()).isTrue();
        assertThat(dry.scanned()).isEqualTo(8);
        assertThat(dry.referenced()).isEqualTo(1);
        assertThat(dry.tooYoung()).isEqualTo(1);
        assertThat(dry.orphans()).isEqualTo(6);
        assertThat(dry.deleted()).isZero();
        assertThat(S3.objects).hasSize(9);

        var real = sweeper().run(false, Duration.ofHours(24), 2, 1000);
        assertThat(real.deleted()).isEqualTo(6);
        assertThat(real.failed()).isZero();
        assertThat(S3.objects.keySet()).containsExactlyInAnyOrder(
            BUCKET + PREFIX + "catalog-export/" + job, BUCKET + PREFIX + "carrier-label/901", BUCKET + PREFIX + "notes.txt");

        var again = sweeper().run(false, Duration.ofHours(24), 2, 1000);
        assertThat(again.deleted()).isZero(); // idempotent

        String metadata = jdbc.queryForObject("""
            select metadata::text from staff_audit_events where action = 'PRIVATE_DOCUMENT_ORPHAN_SWEEP'
            order by id desc limit 1 offset 1
            """, String.class);
        assertThat(metadata).contains("\"deleted\": 6").doesNotContain("invoice/").doesNotContain("catalog-export/");
        assertThat(count("select count(*) from staff_audit_events where action = 'PRIVATE_DOCUMENT_ORPHAN_SWEEP'")).isEqualTo(3);
    }

    @Test
    void objectLeftBehindByACascadedRowDeletionIsSweptAfterTheGracePeriod() {
        long job = exportJobWithFile("catalog-export/0");
        String key = "catalog-export/" + job;
        jdbc.update("update catalog_export_files set storage_key = ? where job_id = ?", key, job);
        putObject(key, Instant.now().minus(Duration.ofDays(2)));

        jdbc.update("delete from catalog_export_jobs where id = ?", job); // cascades to the file row, object stays
        assertThat(S3.objects).hasSize(1);

        assertThat(sweeper().run(false, Duration.ofHours(24), 500, 1000).deleted()).isEqualTo(1);
        assertThat(S3.objects).isEmpty();
    }

    @Test
    void failedDeleteIsReportedAndRetriedOnTheNextRunAndTheCapIsHonoured() {
        Instant old = Instant.now().minus(Duration.ofDays(2));
        putObject("carrier-label/10", old);
        putObject("carrier-label/11", old);
        putObject("carrier-label/12", old);
        S3.failDeletes.add(BUCKET + PREFIX + "carrier-label/10");

        var first = sweeper().run(false, Duration.ofHours(24), 500, 1000);
        assertThat(first.failed()).isEqualTo(1);
        assertThat(first.deleted()).isEqualTo(2);
        assertThat(S3.objects).hasSize(1);

        S3.failDeletes.clear();
        assertThat(sweeper().run(false, Duration.ofHours(24), 500, 1000).deleted()).isEqualTo(1);
        assertThat(S3.objects).isEmpty();

        putObject("carrier-label/20", old);
        putObject("carrier-label/21", old);
        var capped = sweeper().run(false, Duration.ofHours(24), 500, 1);
        assertThat(capped.deleted()).isEqualTo(1);
        assertThat(capped.capped()).isTrue();
        assertThat(S3.objects).hasSize(1);
    }

    @Test
    void objectIsDeletedOnlyAfterTheTransactionCommitsAndFailuresDoNotBreakTheCaller() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        putObject("carrier-label/30", Instant.now());
        tx.executeWithoutResult(status -> {
            PrivateDocumentCleanup.deleteAfterCommit(stores, "s3", "carrier-label/30");
            assertThat(S3.objects).hasSize(1); // not yet
            status.setRollbackOnly();
        });
        assertThat(S3.objects).hasSize(1); // rolled back: the object is still referenced, so it stays

        tx.executeWithoutResult(status -> PrivateDocumentCleanup.deleteAfterCommit(stores, "s3", "carrier-label/30"));
        assertThat(S3.objects).isEmpty();
        tx.executeWithoutResult(status -> PrivateDocumentCleanup.deleteAfterCommit(stores, "s3", "carrier-label/30")); // idempotent

        putObject("carrier-label/31", Instant.now());
        S3.failDeletes.add(BUCKET + PREFIX + "carrier-label/31");
        tx.executeWithoutResult(status -> PrivateDocumentCleanup.deleteAfterCommit(stores, "s3", "carrier-label/31")); // no throw
        assertThat(S3.objects).hasSize(1);

        PrivateDocumentCleanup.deleteAfterCommit(stores, "database", "carrier-label/32"); // inline rows have no object
        PrivateDocumentCleanup.deleteAfterCommit(stores, null, null);
    }
}
