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

@SpringBootTest
class StockAlertSyncIntegrationTests {

    @Autowired JdbcTemplate jdbc;
    @Autowired CatalogProjectionWriter writer;
    @Autowired CatalogSyncRunRepository runs;

    @BeforeEach
    void clean() {
        jdbc.update("delete from stock_alert_events");
        jdbc.update("delete from stock_alert_subscriptions");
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
    void erpSyncZeroToPositiveEnqueuesExactlyOneEventOnlyOnTransition() {
        FakeCatalogGateway gateway = FakeCatalogGateway.single("fake", List.of(product(1, "0.000")), "W1");
        CatalogSyncService service = new CatalogSyncService(gateway, writer, runs);
        service.sync(CatalogSyncMode.FULL);

        Long sku = jdbc.queryForObject("select id from catalog_skus where sku_code = 'SKU-ERP-SA'", Long.class);
        Long account = jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash, email_verified_at)
            values ('sync@example.test', 'sync@example.test', 'x', now()) returning id
            """, Long.class);
        jdbc.update("insert into stock_alert_subscriptions(account_id, sku_id) values (?, ?)", account, sku);

        // positive -> positive and zero -> zero make no event.
        gateway.setSinglePage(List.of(product(2, "0.000")), "W2");
        service.sync(CatalogSyncMode.DELTA);
        assertThat(pending()).isZero();

        gateway.setSinglePage(List.of(product(3, "6.000")), "W3");
        service.sync(CatalogSyncMode.DELTA);
        assertThat(pending()).isEqualTo(1);

        gateway.setSinglePage(List.of(product(4, "9.000")), "W4");
        service.sync(CatalogSyncMode.DELTA);
        assertThat(pending()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from stock_alert_events", Long.class)).isEqualTo(1L);
    }

    private long pending() {
        return jdbc.queryForObject("select count(*) from stock_alert_events where processed_at is null", Long.class);
    }

    private CatalogProductSnapshot product(long revision, String stock) {
        return new CatalogProductSnapshot(
            "ERP-SA", "Sync Ürün",
            new CatalogBrandSnapshot("ERP-BRAND-SA", "Marka"),
            true, revision, "v" + revision, Instant.parse("2026-09-25T10:00:00Z").plusSeconds(revision),
            List.of(new CatalogSkuSnapshot(
                "ERP-SKU-SA", "SKU-ERP-SA", "default", "8690000000002", "AD", "TRY",
                new BigDecimal("20.00"), new BigDecimal("50.00"), null, new BigDecimal(stock),
                true, revision, "v" + revision, Instant.parse("2026-09-25T10:00:00Z").plusSeconds(revision)
            ))
        );
    }
}
