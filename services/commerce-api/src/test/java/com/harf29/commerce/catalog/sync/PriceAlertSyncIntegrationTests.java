package com.harf29.commerce.catalog.sync;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/** The V28 trigger must fire for price changes written by the ERP catalog sync, not only admin edits. */
@SpringBootTest
class PriceAlertSyncIntegrationTests {

    @Autowired JdbcTemplate jdbc;
    @Autowired CatalogProjectionWriter writer;
    @Autowired CatalogSyncRunRepository runs;

    @BeforeEach
    void clean() {
        jdbc.update("delete from price_alert_events");
        jdbc.update("delete from price_alert_subscriptions");
        // the context is shared with other plain-config classes: clear orders/carts that reference accounts and SKUs
        jdbc.update("delete from payment_reconciliation_jobs");
        jdbc.update("delete from payment_attempts");
        jdbc.update("delete from inventory_reservations");
        jdbc.update("delete from commerce_order_events");
        jdbc.update("delete from commerce_shipments");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from pricing_coupon_redemptions");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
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
