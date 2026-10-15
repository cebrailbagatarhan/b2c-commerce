package com.harf29.commerce.invoicing;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.staff.StaffAuditRepository;
import com.harf29.commerce.storage.InMemoryS3;
import com.harf29.commerce.storage.PrivateDocumentBackfillService;
import com.harf29.commerce.storage.PrivateDocumentStores;
import com.harf29.commerce.storage.S3PrivateDocumentStore;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * 7. tur: private document storage with the s3 backend (in-process S3 double) on a real PostgreSQL: new invoice
 * documents are written to the bucket, old database rows stay readable, and the backfill moves them only after
 * size + SHA-256 verification.
 */
class PrivateDocumentS3IntegrationTests extends InvoiceTestBase {
    static final InMemoryS3 S3 = new InMemoryS3();

    @TestConfiguration
    static class S3Config {
        @Bean
        S3PrivateDocumentStore s3PrivateDocumentStore() {
            return new S3PrivateDocumentStore(S3.client, "private-test", "private/", ServerSideEncryption.AES256, null);
        }
    }

    @DynamicPropertySource
    static void s3(DynamicPropertyRegistry registry) {
        registry.add("private-documents.backend", () -> "s3");
        registry.add("invoicing.provider", () -> "fake");
    }

    @Autowired PrivateDocumentStores stores;
    @Autowired StaffAuditRepository audit;

    @BeforeEach
    void resetS3() {
        S3.objects.clear();
        S3.puts.clear();
        S3.corruptReads = false;
        jdbc.update("delete from catalog_export_jobs");
    }

    private PrivateDocumentBackfillService backfill() {
        return new PrivateDocumentBackfillService(jdbc, stores.s3IfConfigured().orElseThrow(), audit);
    }

    private Fixture issued(String email) throws Exception {
        invoiceProperties.setAutoIssue(true);
        Fixture f = payOrder(email, INDIVIDUAL);
        assertThat(worker.runOnce()).isEqualTo(1);
        return f;
    }

    private byte[] customerPdf(Fixture f) {
        long accountId = jdbc.queryForObject("select account_id from commerce_orders where order_key = ?", Long.class, f.orderKey());
        return documents.downloadForCustomer(accountId, f.orderKey()).content();
    }

    /** Turns the s3-stored rows back into legacy rows: bytes in the column, nothing in the bucket. */
    private void makeLegacy() {
        List<Map<String, Object>> rows = jdbc.queryForList("select id, storage_key from invoice_document_files");
        for (Map<String, Object> row : rows) {
            byte[] bytes = S3.objects.get("private-test/private/" + row.get("storage_key"));
            jdbc.update("update invoice_document_files set content = ?, storage_backend = 'database' where id = ?", bytes, row.get("id"));
        }
        S3.objects.clear();
    }

    @Test
    void newInvoiceDocumentsGoToTheBucketAndStreamBackThroughTheApi() throws Exception {
        Fixture f = issued("s3-invoice@example.test");

        List<Map<String, Object>> rows = jdbc.queryForList("select * from invoice_document_files order by format");
        assertThat(rows).hasSize(2);
        for (Map<String, Object> row : rows) {
            assertThat(row.get("storage_backend")).isEqualTo("s3");
            assertThat(row.get("content")).isNull();
            assertThat((String) row.get("storage_key")).startsWith("invoice/");
            assertThat(S3.objects).containsKey("private-test/private/" + row.get("storage_key"));
        }
        assertThat(S3.puts).allSatisfy(p -> {
            assertThat(p.serverSideEncryption()).isEqualTo(ServerSideEncryption.AES256);
            assertThat(p.acl()).isNull();
            assertThat(p.bucket()).isEqualTo("private-test");
        });
        assertThat(new String(customerPdf(f), 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        // the document list still knows the PDF exists although the column is empty
        assertThat(documents.stateForOrder(orderId(f.orderKey())).orElseThrow().hasPdf()).isTrue();
    }

    @Test
    void dryRunChangesNothingAndRealRunVerifiesThenNullsTheColumnIdempotently() throws Exception {
        Fixture f = issued("s3-backfill@example.test");
        makeLegacy();
        byte[] before = customerPdf(f); // legacy row served from the database column
        assertThat(before).isNotEmpty();

        var dry = backfill().run(true, 10, 0);
        assertThat(dry.candidates()).isEqualTo(2);
        assertThat(dry.copied()).isZero();
        assertThat(S3.objects).isEmpty();
        assertThat(count("invoice_document_files where storage_backend = 'database' and content is not null")).isEqualTo(2L);
        assertThat(auditCount("PRIVATE_DOCUMENT_BACKFILL")).isEqualTo(1L);

        var real = backfill().run(false, 1, 0); // batch of 1 exercises the keyset loop
        assertThat(real.copied()).isEqualTo(2);
        assertThat(real.failed()).isZero();
        assertThat(count("invoice_document_files where storage_backend = 's3' and content is null")).isEqualTo(2L);
        assertThat(S3.objects).hasSize(2);
        assertThat(customerPdf(f)).isEqualTo(before); // now served from the bucket, identical bytes
        assertThat(auditCount("PRIVATE_DOCUMENT_BACKFILL")).isEqualTo(2L);

        var again = backfill().run(false, 10, 0);
        assertThat(again.candidates()).isZero();
        assertThat(again.copied()).isZero();
    }

    @Test
    void backfillKeepsTheDatabaseBytesWhenTheCopyDoesNotVerify() throws Exception {
        Fixture f = issued("s3-corrupt@example.test");
        makeLegacy();
        S3.corruptReads = true;

        var result = backfill().run(false, 10, 0);

        assertThat(result.copied()).isZero();
        assertThat(result.failed()).isEqualTo(2);
        assertThat(count("invoice_document_files where storage_backend = 'database' and content is not null")).isEqualTo(2L);
        S3.corruptReads = false;
        assertThat(customerPdf(f)).isNotEmpty();
        // a later healthy run completes the move (resumable)
        assertThat(backfill().run(false, 10, 0).copied()).isEqualTo(2);
    }

    @Test
    void backfillCoversCarrierLabelsAndExportFilesAndHonoursMaxRows() throws Exception {
        Fixture f = payOrder("s3-carrier@example.test", INDIVIDUAL);
        long orderId = orderId(f.orderKey());
        byte[] label = "%PDF-1.4 label".getBytes(StandardCharsets.ISO_8859_1);
        long labelId = jdbc.queryForObject("""
            insert into carrier_shipments(order_id, package_key, idempotency_key, provider, parcel_count, status,
                                          label_format, label_content, label_sha256, label_storage_backend, label_storage_key, carrier_shipment_id, tracking_number)
            values (?, 'P1', 'b2c:test:p1:g1', 'fake', 1, 'CREATED', 'PDF', ?, ?, 'database', 'tmp', 'cs-1', 'TRK1')
            returning id
            """, Long.class, orderId, label, "x".repeat(64));
        jdbc.update("update carrier_shipments set label_storage_key = 'carrier-label/' || id where id = ?", labelId);
        long jobId = jdbc.queryForObject("""
            insert into catalog_export_jobs(format, filters, status, file_name, content_type, file_size, expires_at)
            values ('csv', '{}'::jsonb, 'DONE', 'x.csv', 'text/csv', 6, now() + interval '1 day') returning id
            """, Long.class);
        jdbc.update("insert into catalog_export_files(job_id, content, storage_key) values (?, ?, ?)",
            jobId, "a,b\n1,2".getBytes(StandardCharsets.UTF_8), "catalog-export/" + jobId);

        var limited = backfill().run(false, 10, 1); // max-rows stops after the first row (invoice has no rows here, so the carrier label goes first)
        assertThat(limited.candidates()).isEqualTo(1);

        var rest = backfill().run(false, 10, 0);
        assertThat(limited.copied() + rest.copied()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select label_content is null and label_storage_backend = 's3' from carrier_shipments where id = ?",
            Boolean.class, labelId)).isTrue();
        assertThat(jdbc.queryForObject("select content is null and storage_backend = 's3' from catalog_export_files where job_id = ?",
            Boolean.class, jobId)).isTrue();
        assertThat(S3.objects.get("private-test/private/carrier-label/" + labelId)).isEqualTo(label);
        assertThat(S3.objects.get("private-test/private/catalog-export/" + jobId)).isEqualTo("a,b\n1,2".getBytes(StandardCharsets.UTF_8));
    }
}
