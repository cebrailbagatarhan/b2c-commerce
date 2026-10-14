package com.harf29.commerce.catalog.sync;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** The V28 trigger must fire for price changes written by the ERP catalog sync, not only admin edits. */
@SpringBootTest
@Testcontainers
class PriceAlertSyncIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired JdbcTemplate jdbc;
    @Autowired CatalogProjectionWriter writer;
    @Autowired CatalogSyncRunRepository runs;

    @BeforeEach
    void clean() {
        jdbc.update("delete from price_alert_events");
        jdbc.update("delete from price_alert_subscriptions");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_sync_records");
        jdbc.update("delete from catalog_sync_runs");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_brands");
    }

    @Test
    void erpSyncPriceDropEnqueuesOneEventAndIncreaseDoesNot() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single("fake", List.of(product(1, "50.00")), "W1");
        CatalogSyncService service = new CatalogSyncService(gateway, writer, runs);
        service.sync(CatalogSyncMode.FULL);

        Long sku = jdbc.queryForObject("select id from catalog_skus where sku_code = 'SKU-ERP-PA'", Long.class);
        Long account = jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash, email_verified_at)
            values ('price-sync@example.test', 'price-sync@example.test', 'x', now()) returning id
            """, Long.class);
        jdbc.update("""
            insert into price_alert_subscriptions(account_id, sku_id, price_at_subscription) values (?, ?, 50.00)
            """, account, sku);

        gateway.setSinglePage(List.of(product(2, "60.00")), "W2");
        service.sync(CatalogSyncMode.DELTA);
        assertThat(pending()).isZero();

        gateway.setSinglePage(List.of(product(3, "45.50")), "W3");
        service.sync(CatalogSyncMode.DELTA);
        assertThat(pending()).isEqualTo(1);

        gateway.setSinglePage(List.of(product(4, "40.00")), "W4");
        service.sync(CatalogSyncMode.DELTA);
        assertThat(pending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from price_alert_events", Long.class)).isEqualTo(1L);
    }

    private long pending() {
        return jdbc.queryForObject("select count(*) from price_alert_events where processed_at is null", Long.class);
    }

    private CatalogProductSnapshot product(long revision, String price) {
        return new CatalogProductSnapshot(
            "ERP-PA", "Sync Fiyat Ürün",
            new CatalogBrandSnapshot("ERP-BRAND-PA", "Marka"),
            true, revision, "v" + revision, Instant.parse("2026-09-25T10:00:00Z").plusSeconds(revision),
            List.of(new CatalogSkuSnapshot(
                "ERP-SKU-PA", "SKU-ERP-PA", "default", "8690000000009", "AD", "TRY",
                new BigDecimal("20.00"), new BigDecimal(price), null, new BigDecimal("5.000"),
                true, revision, "v" + revision, Instant.parse("2026-09-25T10:00:00Z").plusSeconds(revision)
            ))
        );
    }
}
