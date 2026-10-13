package com.harf29.commerce.catalog.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.harf29.commerce.jobs.DurableJob;
import com.harf29.commerce.jobs.DurableJobQueue;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class CatalogSyncCoreIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired JdbcTemplate jdbc;
    @Autowired CatalogProjectionWriter writer;
    @Autowired CatalogSyncRunRepository runs;
    @Autowired DurableJobQueue jobs;

    private ExecutorService executor;

    @BeforeEach
    void cleanDatabase() {
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from durable_jobs");
        jdbc.update("delete from catalog_sync_records");
        jdbc.update("delete from catalog_sync_runs");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_product_attribute_values");
        jdbc.update("delete from catalog_attribute_options");
        jdbc.update("delete from catalog_attributes");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("delete from catalog_brands");
        executor = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void stopExecutor() {
        executor.shutdownNow();
    }

    @Test
    void syncIsIdempotentPreservesMerchandisingAndRejectsOlderRevision() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-P-1", "İlk Ürün", 1, "100.00", "8.000")),
            "W-1"
        );
        CatalogSyncService service = service(gateway);

        CatalogSyncResult first = service.sync(CatalogSyncMode.FULL);
        assertThat(first.created()).isEqualTo(2);
        assertThat(first.watermark()).isEqualTo("W-1");

        Long productId = jdbc.queryForObject(
            "select id from catalog_products where erp_product_id = 'ERP-P-1'",
            Long.class
        );
        Long skuId = jdbc.queryForObject(
            "select id from catalog_skus where erp_sku_id = 'ERP-SKU-ERP-P-1'",
            Long.class
        );
        assertThat(productId).isNotNull();
        assertThat(skuId).isNotNull();

        jdbc.update("""
            update catalog_products
            set slug = 'b2c-ozel-slug',
                description = 'B2C zengin açıklama',
                publication_status = 'PUBLISHED',
                published_at = now()
            where id = ?
            """, productId);
        jdbc.update("""
            insert into catalog_product_images(
                product_id, storage_key, cdn_url, media_type, byte_size, width, height, alt_text, sort_order
            )
            values (?, 'catalog/custom.webp', 'https://cdn.example.com/catalog/custom.webp',
                    'image/webp', 500, 400, 400, 'B2C görsel', 0)
            """, productId);

        gateway.setSinglePage(
            List.of(product("ERP-P-1", "Netsis Güncel Ad", 2, "125.50", "4.000")),
            "W-2"
        );
        CatalogSyncResult updated = service.sync(CatalogSyncMode.DELTA);
        assertThat(updated.updated()).isEqualTo(2);

        gateway.setSinglePage(
            List.of(product("ERP-P-1", "Eski Olay", 1, "1.00", "1.000")),
            "W-3"
        );
        CatalogSyncResult stale = service.sync(CatalogSyncMode.DELTA);
        assertThat(stale.stale()).isEqualTo(2);

        gateway.setSinglePage(
            List.of(product("ERP-P-1", "Netsis Güncel Ad", 2, "125.50", "4.000")),
            "W-4"
        );
        CatalogSyncResult repeated = service.sync(CatalogSyncMode.DELTA);
        assertThat(repeated.unchanged()).isEqualTo(2);

        assertThat(jdbc.queryForObject("select count(*) from catalog_products", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from catalog_skus", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select name from catalog_products where id = ?", String.class, productId
        )).isEqualTo("Netsis Güncel Ad");
        assertThat(jdbc.queryForObject(
            "select slug from catalog_products where id = ?", String.class, productId
        )).isEqualTo("b2c-ozel-slug");
        assertThat(jdbc.queryForObject(
            "select description from catalog_products where id = ?", String.class, productId
        )).isEqualTo("B2C zengin açıklama");
        assertThat(jdbc.queryForObject(
            "select publication_status from catalog_products where id = ?", String.class, productId
        )).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject(
            "select count(*) from catalog_product_images where product_id = ?", Integer.class, productId
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select source_revision from catalog_products where id = ?", Long.class, productId
        )).isEqualTo(2L);
        assertThat(jdbc.queryForObject(
            "select source_revision from catalog_skus where id = ?", Long.class, skuId
        )).isEqualTo(2L);
        assertThat(jdbc.queryForObject(
            "select public_price from catalog_skus where id = ?", BigDecimal.class, skuId
        )).isEqualByComparingTo("125.50");
    }

    @Test
    void deltaUsesLastSuccessfulWatermark() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-W", "Watermark Ürün", 1, "50.00", "2.000")),
            "W-100"
        );
        CatalogSyncService service = service(gateway);

        service.sync(CatalogSyncMode.FULL);
        gateway.setSinglePage(
            List.of(product("ERP-W", "Watermark Ürün", 2, "55.00", "2.000")),
            "W-110"
        );

        CatalogSyncResult result = service.sync(CatalogSyncMode.DELTA);

        assertThat(gateway.lastRequest().mode()).isEqualTo(CatalogSyncMode.DELTA);
        assertThat(gateway.lastRequest().watermark()).isEqualTo("W-100");
        assertThat(result.watermark()).isEqualTo("W-110");
    }

    @Test
    void sameRevisionWithDifferentPayloadFailsInsteadOfNondeterministicallyOverwriting() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-C", "Tutarlı", 5, "80.00", "3.000")),
            "W-5"
        );
        CatalogSyncService service = service(gateway);
        service.sync(CatalogSyncMode.FULL);

        gateway.setSinglePage(
            List.of(product("ERP-C", "Aynı Revision Farklı Veri", 5, "99.00", "3.000")),
            "W-6"
        );

        assertThatThrownBy(() -> service.sync(CatalogSyncMode.DELTA))
            .isInstanceOf(CatalogSyncException.class)
            .hasMessageContaining("Conflicting product payload");

        assertThat(jdbc.queryForObject(
            "select name from catalog_products where erp_product_id = 'ERP-C'", String.class
        )).isEqualTo("Tutarlı");
        assertThat(jdbc.queryForObject(
            "select status from catalog_sync_runs order by id desc limit 1", String.class
        )).isEqualTo("FAILED");
    }

    @Test
    void parallelSyncOfTheSameSkuDoesNotCreateDuplicates() throws Exception {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-PAR", "Paralel Ürün", 1, "70.00", "7.000")),
            "W-PAR"
        );
        CatalogSyncService service = service(gateway);
        CountDownLatch start = new CountDownLatch(1);

        Future<CatalogSyncResult> one = executor.submit(() -> {
            start.await();
            return service.sync(CatalogSyncMode.FULL);
        });
        Future<CatalogSyncResult> two = executor.submit(() -> {
            start.await();
            return service.sync(CatalogSyncMode.FULL);
        });

        start.countDown();
        one.get();
        two.get();

        assertThat(jdbc.queryForObject(
            "select count(*) from catalog_products where erp_product_id = 'ERP-PAR'", Integer.class
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select count(*) from catalog_skus where erp_sku_id = 'ERP-SKU-ERP-PAR'", Integer.class
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select count(*) from catalog_sync_runs where status = 'SUCCEEDED'", Integer.class
        )).isEqualTo(2);
    }

    @Test
    void failedPartialFullSyncDoesNotDeactivateProductsThatWereNotYetSeen() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-KEEP", "Korunacak Ürün", 1, "90.00", "9.000")),
            "W-BASE"
        );
        CatalogSyncService service = service(gateway);
        service.sync(CatalogSyncMode.FULL);

        gateway.clearPages();
        gateway.setPage(null, new CatalogSyncPage(
            List.of(product("ERP-NEW", "Yeni Ürün", 1, "30.00", "1.000")),
            "next-page",
            null,
            false
        ));
        gateway.failOnCursor("next-page");

        assertThatThrownBy(() -> service.sync(CatalogSyncMode.FULL))
            .isInstanceOf(CatalogSyncException.class)
            .hasMessageContaining("failure");

        assertThat(jdbc.queryForObject(
            "select is_active from catalog_products where erp_product_id = 'ERP-KEEP'", Boolean.class
        )).isTrue();
        assertThat(jdbc.queryForObject(
            "select count(*) from catalog_products where erp_product_id = 'ERP-NEW'", Integer.class
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select status from catalog_sync_runs order by id desc limit 1", String.class
        )).isEqualTo("FAILED");
    }

    @Test
    void fullErpSyncNeverDeactivatesAdminManagedProducts() {
        Long adminProductId = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, name, is_active, publication_status,
                published_at, source_kind, source_revision
            )
            values (
                'ADMIN-PRODUCT-1', 'admin-product-1', 'Admin Product',
                true, 'PUBLISHED', now(), 'ADMIN', 0
            )
            returning id
            """, Long.class);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (?, 'ADMIN-SKU-1', 'ADMIN-SKU-1', 'default', 'AD', 'TRY',
                    20.00, 199.90, 5.000, true, 0)
            """, adminProductId);

        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-ONLY-1", "ERP Ürün", 1, "50.00", "2.000")),
            "W-ADMIN-PRESERVE"
        );

        service(gateway).sync(CatalogSyncMode.FULL);

        assertThat(jdbc.queryForObject(
            "select is_active from catalog_products where id = ?", Boolean.class, adminProductId
        )).isTrue();
        assertThat(jdbc.queryForObject(
            "select is_active from catalog_skus where erp_sku_id = 'ADMIN-SKU-1'", Boolean.class
        )).isTrue();
    }

    @Test
    void disabledGatewayCreatesAFailedRunAndNeverReturnsFakeSuccess() {
        CatalogSyncService service = service(new DisabledCatalogGateway(
            "netsis",
            "Netsis intentionally disabled"
        ));

        assertThatThrownBy(() -> service.sync(CatalogSyncMode.FULL))
            .isInstanceOf(CatalogSyncException.class)
            .hasMessageContaining("disabled");

        assertThat(jdbc.queryForObject(
            "select status from catalog_sync_runs order by id desc limit 1", String.class
        )).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select count(*) from catalog_products", Integer.class)).isZero();
    }

    @Test
    void durableWorkerRetriesWithBackoffAndRecoversAStaleClaimAfterRestart() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-JOB", "Job Ürünü", 1, "60.00", "6.000")),
            "W-JOB"
        );
        gateway.failOnCursor(null);

        CatalogSyncService service = service(gateway);
        CatalogSyncJobService jobService = new CatalogSyncJobService(jobs);
        CatalogSyncJobWorker worker = new CatalogSyncJobWorker(jobs, service, 1, 30, 300);

        long retryJobId = jobService.enqueue(CatalogSyncMode.DELTA);
        assertThat(worker.runOnce("worker-a")).isTrue();

        DurableJob afterFailure = jobs.find(retryJobId).orElseThrow();
        assertThat(afterFailure.status()).isEqualTo("READY");
        assertThat(afterFailure.attempts()).isEqualTo(1);
        assertThat(afterFailure.availableAt()).isAfter(Instant.now());
        assertThat(afterFailure.lastError()).contains("failure");

        gateway.clearFailures();
        jdbc.update("update durable_jobs set available_at = now() where id = ?", retryJobId);
        assertThat(worker.runOnce("worker-b")).isTrue();

        DurableJob afterRetry = jobs.find(retryJobId).orElseThrow();
        assertThat(afterRetry.status()).isEqualTo("SUCCEEDED");
        assertThat(afterRetry.attempts()).isEqualTo(2);

        long restartJobId = jobService.enqueue(CatalogSyncMode.FULL);
        DurableJob claimed = jobs.claimNext(CatalogSyncJobService.JOB_TYPE, "dead-worker").orElseThrow();
        assertThat(claimed.id()).isEqualTo(restartJobId);
        assertThat(claimed.attempts()).isEqualTo(1);

        jdbc.update(
            "update durable_jobs set locked_at = now() - interval '10 minutes' where id = ?",
            restartJobId
        );

        CatalogSyncJobWorker restartedWorker = new CatalogSyncJobWorker(jobs, service, 1, 1, 10);
        assertThat(restartedWorker.runOnce("worker-after-restart")).isTrue();

        DurableJob recovered = jobs.find(restartJobId).orElseThrow();
        assertThat(recovered.status()).isEqualTo("SUCCEEDED");
        assertThat(recovered.attempts()).isEqualTo(2);
    }

    @Test
    void oneBadProductDoesNotBlockOthersAndHoldsBackTheWatermark() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(
                product("ERP-BAD", "Tutarlı", 5, "80.00", "3.000"),
                product("ERP-OK", "Normal", 1, "10.00", "1.000")
            ),
            "W-1"
        );
        CatalogSyncService service = service(gateway);
        service.sync(CatalogSyncMode.FULL);

        gateway.setSinglePage(
            List.of(
                product("ERP-BAD", "Aynı Revision Farklı Veri", 5, "99.00", "3.000"),
                product("ERP-OK", "Normal", 2, "12.00", "7.000")
            ),
            "W-2"
        );

        assertThatThrownBy(() -> service.sync(CatalogSyncMode.DELTA))
            .isInstanceOf(CatalogSyncException.class)
            .hasMessageContaining("Conflicting product payload");

        // The healthy product was still updated.
        assertThat(jdbc.queryForObject(
            "select public_price from catalog_skus where erp_sku_id = 'ERP-SKU-ERP-OK'", BigDecimal.class
        )).isEqualByComparingTo("12.00");
        // The failure is recorded and the run is FAILED, so the watermark is not advanced.
        assertThat(jdbc.queryForObject(
            "select count(*) from catalog_sync_records where operation = 'ERROR' and external_id = 'ERP-BAD'",
            Integer.class
        )).isEqualTo(1);
        assertThat(runs.lastSuccessfulWatermark("fake-netsis")).contains("W-1");

        // The next DELTA starts from the old watermark and re-reads the failed product.
        gateway.setSinglePage(List.of(product("ERP-BAD", "Düzeltildi", 6, "99.00", "3.000")), "W-3");
        CatalogSyncResult retried = service.sync(CatalogSyncMode.DELTA);
        assertThat(gateway.lastRequest().watermark()).isEqualTo("W-1");
        assertThat(retried.watermark()).isEqualTo("W-3");
    }

    @Test
    void exhaustedStaleJobBecomesDeadAndHeartbeatKeepsLeaseAlive() {
        long exhausted = jobs.enqueue("test-exhausted", "k1", "{}", 1, Instant.now());
        jobs.claimNext("test-exhausted", "w1").orElseThrow();
        jdbc.update("update durable_jobs set locked_at = now() - interval '10 minutes' where id = ?", exhausted);
        jobs.recoverStale("test-exhausted", java.time.Duration.ofSeconds(60));
        assertThat(jobs.find(exhausted).orElseThrow().status()).isEqualTo("DEAD");

        long leased = jobs.enqueue("test-lease", "k2", "{}", 5, Instant.now());
        jobs.claimNext("test-lease", "w1").orElseThrow();
        jdbc.update("update durable_jobs set locked_at = now() - interval '10 minutes' where id = ?", leased);
        assertThat(jobs.extendLease(leased, "w1")).isTrue();
        assertThat(jobs.extendLease(leased, "other")).isFalse();
        jobs.recoverStale("test-lease", java.time.Duration.ofSeconds(60));
        assertThat(jobs.find(leased).orElseThrow().status()).isEqualTo("RUNNING");
    }

    @Test
    void workerSurvivesLosingJobOwnershipDuringALongSync() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single(
            "fake-netsis",
            List.of(product("ERP-LOST", "Kayıp", 1, "10.00", "1.000")),
            "W-L"
        );
        CatalogSyncService stealing = new CatalogSyncService(gateway, writer, runs) {
            @Override
            public CatalogSyncResult sync(CatalogSyncMode mode) {
                jdbc.update("update durable_jobs set status = 'READY', locked_by = null, locked_at = null");
                return super.sync(mode);
            }
        };
        CatalogSyncJobWorker worker = new CatalogSyncJobWorker(jobs, stealing, 120, 1, 10);
        new CatalogSyncJobService(jobs).enqueue(CatalogSyncMode.FULL);

        assertThat(worker.runOnce("worker-a")).isTrue();
    }

    private CatalogSyncService service(CatalogGateway gateway) {
        return new CatalogSyncService(gateway, writer, runs);
    }

    private CatalogProductSnapshot product(
        String productId,
        String name,
        long revision,
        String price,
        String stock
    ) {
        return new CatalogProductSnapshot(
            productId,
            name,
            new CatalogBrandSnapshot("ERP-BRAND-1", "29 Harf Test"),
            true,
            revision,
            "v" + revision,
            Instant.parse("2026-09-25T10:00:00Z").plusSeconds(revision),
            List.of(new CatalogSkuSnapshot(
                "ERP-SKU-" + productId,
                "SKU-" + productId,
                "default",
                "8690000000001",
                "AD",
                "TRY",
                new BigDecimal("20.00"),
                new BigDecimal(price),
                null,
                new BigDecimal(stock),
                true,
                revision,
                "v" + revision,
                Instant.parse("2026-09-25T10:00:00Z").plusSeconds(revision)
            ))
        );
    }
}
