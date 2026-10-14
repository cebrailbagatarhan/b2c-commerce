package com.harf29.commerce.catalog.sync;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Anomaly detection through the real ERP sync path (defaults: drop 70%/20, jump 300%/100, price 30%/70%). */
@SpringBootTest
@Testcontainers
class CatalogAnomalySyncIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired JdbcTemplate jdbc;
    @Autowired CatalogProjectionWriter writer;
    @Autowired CatalogSyncRunRepository runs;

    private FakeCatalogGateway gateway;
    private CatalogSyncService service;
    private long revision;

    @BeforeEach
    void clean() {
        jdbc.update("delete from catalog_anomalies");
        jdbc.update("delete from stock_alert_events");
        jdbc.update("delete from inventory_reservations");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_sync_records");
        jdbc.update("delete from catalog_sync_runs");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_brands");
        gateway = FakeCatalogGateway.single("anomaly", List.of(), "W0");
        service = new CatalogSyncService(gateway, writer, runs);
        revision = 0;
    }

    @Test
    void stockDropJumpAndNegativeStockAreRecorded() {
        sync("50.00", "100", true);
        assertThat(anomalies()).as("a created SKU with normal values is not an anomaly").isEmpty();

        sync("50.00", "10", true); // -90 units / -90%
        sync("50.00", "500", true); // +490 units / +4900%
        sync("50.00", "0", true); // -500 units / -100%, wiped out
        sync("50.00", "-3", true); // ERP reports an oversold SKU

        List<Map<String, Object>> rows = anomalies();
        assertThat(rows).extracting(r -> r.get("anomaly_type")).containsExactly(
            "STOCK_DROP", "STOCK_JUMP", "STOCK_DROP", "NEGATIVE_STOCK");
        assertThat(rows).extracting(r -> r.get("severity")).containsExactly("WARNING", "WARNING", "CRITICAL", "CRITICAL");
        assertThat(rows).extracting(r -> r.get("source")).containsOnly("ERP_SYNC");
        assertThat(rows).allSatisfy(r -> assertThat(r.get("sync_run_id")).isNotNull());
        assertThat((BigDecimal) rows.get(0).get("old_value")).isEqualByComparingTo("100");
        assertThat((BigDecimal) rows.get(0).get("new_value")).isEqualByComparingTo("10");
        assertThat((BigDecimal) rows.get(0).get("change_percent")).isEqualByComparingTo("-90");
        assertThat((BigDecimal) rows.get(1).get("change_percent")).isEqualByComparingTo("4900");
        assertThat((BigDecimal) rows.get(3).get("new_value")).isEqualByComparingTo("-3");
        assertThat(rows.get(0).get("sku_code")).isEqualTo("SKU-AN");
        assertThat(rows.get(0).get("product_name")).isEqualTo("Anomali ürünü");
        // The public projection never goes negative.
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where erp_sku_id = 'ERP-SKU-AN'", BigDecimal.class))
            .isEqualByComparingTo("0");
    }

    @Test
    void changesBelowTheThresholdsAreNotAnomalies() {
        sync("100.00", "100", true);
        sync("100.00", "60", true); // -40%: under 70%
        sync("100.00", "25", true); // 60 -> 25 = -58%: under 70%
        assertThat(anomalies()).isEmpty();
        sync("100.00", "240", true); // 25 -> 240 = +215 units and +860%: over both jump thresholds
        assertThat(count("STOCK_DROP")).isZero();
        assertThat(count("STOCK_JUMP")).isEqualTo(1);

        jdbc.update("delete from catalog_anomalies");
        sync("100.00", "260", true); // +20 units: under the 100 unit threshold
        sync("100.00", "5", true); // -255 units, -98%: drop
        assertThat(count("STOCK_JUMP")).isZero();
        assertThat(count("STOCK_DROP")).isEqualTo(1);
        jdbc.update("delete from catalog_anomalies");
        sync("100.00", "1", true); // 5 -> 1: -80% but only 4 units: under the 20 unit threshold
        assertThat(anomalies()).isEmpty();
        sync("110.00", "1", true); // +10% price
        sync("80.00", "1", true); // -27%: under 30%
        assertThat(anomalies()).isEmpty();
    }

    @Test
    void priceMovesZeroAndRemovalAreRecorded() {
        sync("100.00", "50", true);
        sync("140.00", "50", true); // +40% -> warning
        sync("70.00", "50", true); // -50% -> warning
        sync("15.00", "50", true); // -78.57% -> critical
        sync("0.00", "50", true); // zero -> critical
        sync("20.00", "50", true); // 0 -> 20: back from zero, old price not positive -> nothing
        sync(null, "50", true); // price removed -> critical

        List<Map<String, Object>> rows = anomalies();
        assertThat(rows).extracting(r -> r.get("anomaly_type")).containsExactly(
            "PRICE_INCREASE", "PRICE_DROP", "PRICE_DROP", "PRICE_ZERO", "PRICE_ZERO");
        assertThat(rows).extracting(r -> r.get("severity")).containsExactly(
            "WARNING", "WARNING", "CRITICAL", "CRITICAL", "CRITICAL");
        assertThat((BigDecimal) rows.get(0).get("change_percent")).isEqualByComparingTo("40");
        assertThat((BigDecimal) rows.get(2).get("change_percent")).isEqualByComparingTo("-78.57");
        assertThat(rows.get(4).get("new_value")).isNull();
    }

    @Test
    void unchangedSyncCreatesNoAnomalyEvenAfterAnEarlierOne() {
        sync("100.00", "100", true);
        sync("100.00", "5", true);
        assertThat(anomalies()).hasSize(1);
        // Same values re-delivered (new revision, identical content) and a repeated delta.
        sync("100.00", "5", true);
        sync("100.00", "5", true);
        gateway.setSinglePage(List.of(product("100.00", "5", true, revision)), "WX");
        service.sync(CatalogSyncMode.DELTA);
        assertThat(anomalies()).hasSize(1);
    }

    @Test
    void deactivationWithOpenOrdersIsCriticalOrWarningAndSilentOtherwise() {
        sync("100.00", "100", true);
        long sku = jdbc.queryForObject("select id from catalog_skus where erp_sku_id = 'ERP-SKU-AN'", Long.class);
        sync("100.00", "100", false); // no open orders
        assertThat(anomalies()).isEmpty();
        sync("100.00", "100", true);

        long account = account();
        long paid = order(account, "PAID", "UNFULFILLED", sku);
        sync("100.00", "100", false);
        List<Map<String, Object>> rows = anomalies();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().get("anomaly_type")).isEqualTo("SKU_DEACTIVATED_WITH_OPEN_ORDERS");
        assertThat(rows.getFirst().get("severity")).isEqualTo("CRITICAL");
        assertThat(rows.getFirst().get("detail").toString()).contains("\"unfulfilledPaidOrders\": 1");

        // Only a live (unexpired) reservation of an unpaid order -> warning.
        jdbc.update("delete from catalog_anomalies");
        jdbc.update("update commerce_orders set fulfilment_status = 'DELIVERED' where id = ?", paid);
        sync("100.00", "100", true);
        long awaiting = order(account, "AWAITING_PAYMENT", "UNFULFILLED", sku);
        jdbc.update("insert into inventory_reservations(order_id, sku_id, quantity, status, expires_at) values (?, ?, 1, 'HELD', now() + interval '10 minutes')",
            awaiting, sku);
        sync("100.00", "100", false);
        rows = anomalies();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().get("severity")).isEqualTo("WARNING");
        assertThat(rows.getFirst().get("detail").toString()).contains("\"heldReservations\": 1");
    }

    @Test
    void fullSyncReconciliationRecordsDeactivationOfSkusLeftOutOfTheErp() {
        sync("100.00", "100", true);
        long sku = jdbc.queryForObject("select id from catalog_skus where erp_sku_id = 'ERP-SKU-AN'", Long.class);
        order(account(), "PAID", "PREPARING", sku);

        // A FULL sync that no longer contains the product reconciles (deactivates) its SKU.
        revision++;
        gateway.setSinglePage(List.of(otherProduct()), "WF");
        service.sync(CatalogSyncMode.FULL);

        assertThat(jdbc.queryForObject("select is_active from catalog_skus where id = ?", Boolean.class, sku)).isFalse();
        List<Map<String, Object>> rows = anomalies();
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().get("source")).isEqualTo("ERP_RECONCILE");
        assertThat(rows.getFirst().get("anomaly_type")).isEqualTo("SKU_DEACTIVATED_WITH_OPEN_ORDERS");
        assertThat(rows.getFirst().get("severity")).isEqualTo("CRITICAL");
    }

    @Test
    void recordingFailureNeverAbortsTheSync() {
        sync("100.00", "100", true);
        jdbc.execute("alter table catalog_anomalies rename to catalog_anomalies_hidden");
        try {
            sync("100.00", "1", true); // would be a CRITICAL-grade drop, but the insert fails
        } finally {
            jdbc.execute("alter table catalog_anomalies_hidden rename to catalog_anomalies");
        }
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where erp_sku_id = 'ERP-SKU-AN'", BigDecimal.class))
            .isEqualByComparingTo("1");
        assertThat(jdbc.queryForObject("select status from catalog_sync_runs order by id desc limit 1", String.class)).isEqualTo("SUCCEEDED");
    }

    @Test
    void anomaliesShareTheTransactionOfTheirCatalogChange() {
        sync("100.00", "100", true);
        // ERP-SKU-AN is applied first (sorted by id) and drops; ERP-SKU-ZZ is owned by another product
        // so the product's transaction fails and everything - including the anomaly - rolls back.
        revision++;
        CatalogProductSnapshot owner = new CatalogProductSnapshot("ERP-OWNER", "Sahip", new CatalogBrandSnapshot("ERP-BRAND-AN", "Marka"),
            true, revision, "v" + revision, at(revision), List.of(sku("ERP-SKU-ZZ", "SKU-ZZ", "10.00", "5", true)));
        gateway.setSinglePage(List.of(owner), "WO");
        service.sync(CatalogSyncMode.DELTA);

        revision++;
        CatalogProductSnapshot conflicting = new CatalogProductSnapshot("ERP-AN", "Anomali ürünü", new CatalogBrandSnapshot("ERP-BRAND-AN", "Marka"),
            true, revision, "v" + revision, at(revision),
            List.of(sku("ERP-SKU-AN", "SKU-AN", "100.00", "1", true), sku("ERP-SKU-ZZ", "SKU-ZZ", "10.00", "5", true)));
        gateway.setSinglePage(List.of(conflicting), "WC");
        assertThatThrownBy(() -> service.sync(CatalogSyncMode.DELTA)).isInstanceOf(CatalogSyncException.class);

        assertThat(anomalies()).isEmpty();
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where erp_sku_id = 'ERP-SKU-AN'", BigDecimal.class))
            .isEqualByComparingTo("100");
    }

    // ---- helpers ---------------------------------------------------------

    private void sync(String price, String stock, boolean active) {
        revision++;
        gateway.setSinglePage(List.of(product(price, stock, active, revision)), "W" + revision);
        service.sync(CatalogSyncMode.DELTA);
    }

    private CatalogProductSnapshot product(String price, String stock, boolean active, long rev) {
        return new CatalogProductSnapshot("ERP-AN", "Anomali ürünü", new CatalogBrandSnapshot("ERP-BRAND-AN", "Marka"),
            true, rev, "v" + rev, at(rev), List.of(sku("ERP-SKU-AN", "SKU-AN", price, stock, active, rev)));
    }

    private CatalogProductSnapshot otherProduct() {
        return new CatalogProductSnapshot("ERP-OTHER", "Diğer ürün", new CatalogBrandSnapshot("ERP-BRAND-AN", "Marka"),
            true, revision, "v" + revision, at(revision), List.of(sku("ERP-SKU-OT", "SKU-OT", "10.00", "5", true)));
    }

    private CatalogSkuSnapshot sku(String erpId, String code, String price, String stock, boolean active) {
        return sku(erpId, code, price, stock, active, revision);
    }

    private CatalogSkuSnapshot sku(String erpId, String code, String price, String stock, boolean active, long rev) {
        return new CatalogSkuSnapshot(erpId, code, "default", "8690000000" + code.length() + erpId.length(), "AD", "TRY",
            new BigDecimal("20.00"), price == null ? null : new BigDecimal(price), null, new BigDecimal(stock),
            active, rev, "v" + rev, at(rev));
    }

    private static Instant at(long rev) {
        return Instant.parse("2026-10-01T10:00:00Z").plusSeconds(rev);
    }

    private List<Map<String, Object>> anomalies() {
        return jdbc.queryForList("select * from catalog_anomalies order by id");
    }

    private long count(String type) {
        return jdbc.queryForObject("select count(*) from catalog_anomalies where anomaly_type = ?", Long.class, type);
    }

    private long account() {
        return jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash, email_verified_at)
            values ('anomaly@example.test', 'anomaly@example.test', 'x', now())
            on conflict (normalized_email) do update set email = excluded.email returning id
            """, Long.class);
    }

    private long order(long account, String status, String fulfilment, long skuId) {
        OffsetDateTime now = OffsetDateTime.now();
        String key = java.util.UUID.randomUUID().toString().replace("-", "");
        Long cart = jdbc.queryForObject("insert into commerce_carts(customer_account_id, status) values (?, 'ABANDONED') returning id", Long.class, account);
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, shipping_method, terms_version, terms_accepted_at,
                quote_fingerprint, quoted_grand_total, step, expires_at, closed_at)
            values (?, ?, 'STANDARD', 'v1', ?, repeat('d', 64), 10, 'PAYMENT', ?, ?) returning id
            """, Long.class, account, cart, now, now.plusMinutes(30), now);
        long orderId = jdbc.queryForObject("""
            insert into commerce_orders(order_key, account_id, checkout_draft_id, idempotency_key, status, fulfilment_status,
                currency, merchandise_gross, discount, shipping_gross, net_total, vat_total, grand_total, shipping_method,
                shipping_address_snapshot, billing_address_snapshot, terms_version, terms_accepted_at, quote_fingerprint,
                reservation_expires_at, paid_at)
            values (?, ?, ?, ?, ?, ?, 'TRY', 10, 0, 0, 8.33, 1.67, 10, 'STANDARD', '{}'::jsonb, '{}'::jsonb, 'v1', ?,
                repeat('e', 64), ?, ?) returning id
            """, Long.class, "ord_" + key, account, draft, "idem-" + key, status, fulfilment, now, now.plusMinutes(30),
            "PAID".equals(status) ? now : null);
        jdbc.update("""
            insert into commerce_order_lines(order_id, line_no, sku_id, sku_code, product_slug, product_name, quantity,
                unit_gross, vat_rate, original_gross, discount, net, vat, gross)
            values (?, 1, ?, 'SKU-AN', 'anomali', 'Anomali ürünü', 1, 10, 20, 10, 0, 8.33, 1.67, 10)
            """, orderId, skuId);
        return orderId;
    }
}
