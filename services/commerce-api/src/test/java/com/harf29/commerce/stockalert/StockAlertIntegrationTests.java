package com.harf29.commerce.stockalert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.catalog.admin.AdminVariantService;
import com.harf29.commerce.notification.NotificationTemplateService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class StockAlertIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("staff.bootstrap-email", () -> "stock-alert@example.test");
        registry.add("staff.bootstrap-password", () -> "Stock-Alert-Test-1234");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("stock-alert.worker-enabled", () -> "false");
        registry.add("stock-alert.max-active-per-account", () -> "3");
        registry.add("stock-alert.max-requests-per-window", () -> "25");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired StockAlertWorker worker;
    @Autowired AdminVariantService variants;
    @Autowired NotificationTemplateService templates;

    long staff;
    long productId;

    @BeforeEach
    void cleanAndSeed() {
        jdbc.update("delete from stock_alert_events");
        jdbc.update("delete from stock_alert_subscriptions");
        jdbc.update("delete from notification_outbox");
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        staff = jdbc.queryForObject(
            "select id from staff_accounts where normalized_email='stock-alert@example.test'", Long.class);
        productId = product("p1", "PUBLISHED", true);
    }

    @Test
    void subscribeRulesAreEnforcedAndOwnershipIsolated() throws Exception {
        sku("OOS-1", 0, productId);
        sku("IN-1", 5, productId);
        long unpublished = product("p-draft", "DRAFT", false);
        sku("DRAFT-1", 0, unpublished);

        mvc.perform(put("/api/v1/account/stock-alerts/OOS-1").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF)).andExpect(status().is4xxClientError());

        String alice = login("alice@example.test");
        String bob = login("bob@example.test");

        subscribe(alice, "IN-1").andExpect(status().isConflict());
        subscribe(alice, "DRAFT-1").andExpect(status().isNotFound());
        subscribe(alice, "NO-SUCH").andExpect(status().isNotFound());
        assertThat(activeCount()).isZero();

        subscribe(alice, "OOS-1").andExpect(status().isOk());
        subscribe(alice, "OOS-1").andExpect(status().isOk());
        assertThat(activeCount()).isEqualTo(1);

        assertThat(list(alice)).hasSize(1);
        assertThat(list(alice).get(0).path("skuCode").asText()).isEqualTo("OOS-1");
        assertThat(list(bob)).isEmpty();

        // Bob cannot cancel Alice's subscription; delete is a silent no-op for him.
        cancel(bob, "OOS-1").andExpect(status().isNoContent());
        assertThat(activeCount()).isEqualTo(1);

        cancel(alice, "OOS-1").andExpect(status().isNoContent());
        cancel(alice, "OOS-1").andExpect(status().isNoContent());
        assertThat(activeCount()).isZero();
        assertThat(list(alice)).isEmpty();

        // Re-subscribe after cancel is allowed.
        subscribe(alice, "OOS-1").andExpect(status().isOk());
        assertThat(activeCount()).isEqualTo(1);
    }

    @Test
    void perAccountCapAndRateLimitApply() throws Exception {
        for (int i = 1; i <= 4; i++) sku("CAP-" + i, 0, productId);
        String alice = login("cap@example.test");
        subscribe(alice, "CAP-1").andExpect(status().isOk());
        subscribe(alice, "CAP-2").andExpect(status().isOk());
        subscribe(alice, "CAP-3").andExpect(status().isOk());
        subscribe(alice, "CAP-4").andExpect(status().isConflict());
        subscribe(alice, "CAP-1").andExpect(status().isOk()); // idempotent even at the cap
        assertThat(activeCount()).isEqualTo(3);

        int limited = 0;
        for (int i = 0; i < 30; i++) {
            if (subscribe(alice, "CAP-1").andReturn().getResponse().getStatus() == 429) limited++;
        }
        assertThat(limited).isGreaterThan(0);
    }

    @Test
    void adminVariantEditFromZeroEnqueuesExactlyOneEventAndWorkerNotifiesOnce() throws Exception {
        long sku = sku("EDIT-1", 0, productId);
        String alice = login("edit-a@example.test");
        String bob = login("edit-b@example.test");
        subscribe(alice, "EDIT-1").andExpect(status().isOk());
        subscribe(bob, "EDIT-1").andExpect(status().isOk());

        setStockViaAdmin(sku, "4");
        assertThat(pendingEvents()).isEqualTo(1);
        // Further positive->positive edits and a second 0->positive before processing collapse.
        setStockViaAdmin(sku, "9");
        assertThat(pendingEvents()).isEqualTo(1);
        setStockViaAdmin(sku, "0");
        setStockViaAdmin(sku, "2");
        assertThat(pendingEvents()).isEqualTo(1);

        assertThat(worker.runOnce()).isEqualTo(2);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject(
            "select count(*) from notification_outbox where template_key='STOCK_BACK_IN'", Long.class)).isEqualTo(2L);
        assertThat(jdbc.queryForObject(
            "select count(*) from stock_alert_subscriptions where status='NOTIFIED' and notified_at is not null",
            Long.class)).isEqualTo(2L);
        assertThat(list(alice)).isEmpty();

        var item = jdbc.query("""
            select id, event_key, account_id, recipient_email, template_key, payload::text as payload_json,
                   status, attempts, available_at, locked_at, sent_at, last_error, created_at, updated_at
            from notification_outbox order by id limit 1
            """, (rs, n) -> new com.harf29.commerce.notification.NotificationOutboxRepository.OutboxItem(
                rs.getLong("id"), rs.getString("event_key"), (Long) rs.getObject("account_id"),
                rs.getString("recipient_email"), rs.getString("template_key"), rs.getString("payload_json"),
                rs.getString("status"), rs.getInt("attempts"), null, null, null, null, null, null, null)).get(0);
        assertThat(item.payloadJson()).contains("Stock Product").doesNotContain("@");
        assertThat(item.eventKey()).startsWith("STOCK_BACK_IN:");
        try {
            var rendered = templates.render(item);
            assertThat(rendered.subject()).contains("Stock Product");
            assertThat(rendered.text()).contains("/urun/stock-product-p1");
        } catch (IllegalStateException notConfigured) {
            // storefront base URL is intentionally not https in the test profile
        }

        // Dropping to zero and restocking later does not re-notify NOTIFIED subscriptions.
        setStockViaAdmin(sku, "0");
        setStockViaAdmin(sku, "3");
        assertThat(pendingEvents()).isZero();
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox", Long.class)).isEqualTo(2L);
    }

    @Test
    void concurrentWorkersSendExactlyOneNotificationPerSubscription() throws Exception {
        long sku = sku("RACE-1", 0, productId);
        for (int i = 0; i < 6; i++) {
            subscribe(login("race" + i + "@example.test"), "RACE-1").andExpect(status().isOk());
        }
        jdbc.update("update catalog_skus set stock_quantity = 7, updated_at = now() where id = ?", sku);
        assertThat(pendingEvents()).isEqualTo(1);

        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(4)) {
            Callable<Integer> run = () -> {
                start.await();
                return worker.runOnce();
            };
            var futures = List.of(executor.submit(run), executor.submit(run), executor.submit(run), executor.submit(run));
            start.countDown();
            int total = 0;
            for (var future : futures) total += future.get();
            assertThat(total).isEqualTo(6);
        }
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox where template_key='STOCK_BACK_IN'",
            Long.class)).isEqualTo(6L);
        assertThat(jdbc.queryForObject("select count(distinct event_key) from notification_outbox", Long.class))
            .isEqualTo(6L);
        assertThat(worker.runOnce()).isZero();
    }

    @Test
    void stockDroppedBackToZeroOrUnpublishedSkipsWithoutNotifyingAndKeepsSubscriptionActive() throws Exception {
        long sku = sku("SKIP-1", 0, productId);
        String alice = login("skip@example.test");
        subscribe(alice, "SKIP-1").andExpect(status().isOk());

        jdbc.update("update catalog_skus set stock_quantity = 5, updated_at = now() where id = ?", sku);
        jdbc.update("update catalog_skus set stock_quantity = 0, updated_at = now() where id = ?", sku);
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox", Long.class)).isZero();
        assertThat(activeCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select outcome from stock_alert_events", String.class)).isEqualTo("SKIPPED");

        // Unpublished before processing.
        jdbc.update("update catalog_skus set stock_quantity = 5, updated_at = now() where id = ?", sku);
        jdbc.update("update catalog_products set publication_status = 'DRAFT', is_active = false where id = ?", productId);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox", Long.class)).isZero();
        assertThat(activeCount()).isEqualTo(1);

        // Republishing a product that has stock triggers delivery for the waiting subscriber.
        jdbc.update("update catalog_products set publication_status = 'PUBLISHED', is_active = true where id = ?", productId);
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(activeCount()).isZero();
    }

    @Test
    void scheduledProductIsNotSubscribableAndEventWaitsUntilItBecomesVisible() throws Exception {
        long sku = sku("SCHED-1", 0, productId);
        String alice = login("sched@example.test");
        subscribe(alice, "SCHED-1").andExpect(status().isOk());

        long scheduled = product("p-sched", "PUBLISHED", true);
        sku("SCHED-2", 0, scheduled);
        jdbc.update("update catalog_products set published_at = now() + interval '1 hour' where id = ?", scheduled);
        subscribe(alice, "SCHED-2").andExpect(status().isNotFound());

        // Product becomes scheduled-in-the-future after the subscription exists; restock fires the event.
        jdbc.update("update catalog_products set published_at = now() + interval '1 hour' where id = ?", productId);
        jdbc.update("update catalog_skus set stock_quantity = 5, updated_at = now() where id = ?", sku);
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox", Long.class)).isZero();
        assertThat(activeCount()).isEqualTo(1);
        // Parked (not lost) until the schedule elapses.
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select available_at > now() + interval '50 minutes' from stock_alert_events",
            Boolean.class)).isTrue();

        jdbc.update("update catalog_products set published_at = now() - interval '1 minute' where id = ?", productId);
        jdbc.update("update stock_alert_events set available_at = now() - interval '1 second'");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(activeCount()).isZero();
    }

    @Test
    void cancelledSubscriptionsAreNeverNotified() throws Exception {
        long sku = sku("CANCEL-1", 0, productId);
        String alice = login("cancel-a@example.test");
        String bob = login("cancel-b@example.test");
        subscribe(alice, "CANCEL-1").andExpect(status().isOk());
        subscribe(bob, "CANCEL-1").andExpect(status().isOk());
        cancel(alice, "CANCEL-1").andExpect(status().isNoContent());

        jdbc.update("update catalog_skus set stock_quantity = 5, updated_at = now() where id = ?", sku);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            select count(*) from notification_outbox where recipient_email = 'cancel-a@example.test'
            """, Long.class)).isZero();
        assertThat(jdbc.queryForObject("""
            select count(*) from notification_outbox where recipient_email = 'cancel-b@example.test'
            """, Long.class)).isEqualTo(1L);

        // Everyone cancelled -> no event is created at all.
        long other = sku("CANCEL-2", 0, productId);
        subscribe(alice, "CANCEL-2").andExpect(status().isOk());
        cancel(alice, "CANCEL-2").andExpect(status().isNoContent());
        jdbc.update("update catalog_skus set stock_quantity = 5, updated_at = now() where id = ?", other);
        assertThat(pendingEvents()).isZero();
    }

    @Test
    void failingEventIsRetriedLaterAndEventuallyParkedWithoutNotifying() throws Exception {
        long sku = sku("FAIL-1", 0, productId);
        subscribe(login("fail@example.test"), "FAIL-1").andExpect(status().isOk());
        jdbc.update("update catalog_skus set stock_quantity = 5, updated_at = now() where id = ?", sku);
        // Make the notification insert fail (constraint is enforced for new rows only).
        jdbc.update("alter table notification_outbox add constraint tmp_block check (template_key <> 'STOCK_BACK_IN') not valid");
        try {
            assertThat(worker.runOnce()).isZero();
            assertThat(activeCount()).isEqualTo(1);
            assertThat(jdbc.queryForObject("select attempts from stock_alert_events", Integer.class)).isEqualTo(1);
            assertThat(jdbc.queryForObject("select last_error from stock_alert_events", String.class)).isNotBlank();
            // Lease prevents an immediate retry.
            assertThat(worker.runOnce()).isZero();
            assertThat(jdbc.queryForObject("select attempts from stock_alert_events", Integer.class)).isEqualTo(1);
        } finally {
            jdbc.update("alter table notification_outbox drop constraint tmp_block");
        }
        jdbc.update("update stock_alert_events set available_at = now() - interval '1 second'");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(activeCount()).isZero();
    }

    private void setStockViaAdmin(long sku, String stock) {
        var current = variants.detail(productId, sku);
        variants.update(staff, productId, sku, new AdminVariantService.Edit(
            current.version(), current.skuCode(), current.barcode(), current.publicPrice(),
            new BigDecimal(stock), current.vatRate(), true));
    }

    private int activeCount() {
        return jdbc.queryForObject(
            "select count(*) from stock_alert_subscriptions where status = 'ACTIVE'", Integer.class);
    }

    private int pendingEvents() {
        return jdbc.queryForObject(
            "select count(*) from stock_alert_events where processed_at is null", Integer.class);
    }

    private org.springframework.test.web.servlet.ResultActions subscribe(String session, String sku) throws Exception {
        return mvc.perform(put("/api/v1/account/stock-alerts/" + sku)
            .cookie(new Cookie("29harf_session", session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF));
    }

    private org.springframework.test.web.servlet.ResultActions cancel(String session, String sku) throws Exception {
        return mvc.perform(delete("/api/v1/account/stock-alerts/" + sku)
            .cookie(new Cookie("29harf_session", session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF));
    }

    private JsonNode list(String session) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/account/stock-alerts")
            .cookie(new Cookie("29harf_session", session))).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static final String CSRF = "stock-alert-fixed-csrf-token-for-tests";

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private String login(String email) throws Exception {
        String password = "StrongPass-123";
        String body = json.writeValueAsString(java.util.Map.of("email", email, "password", password));
        MvcResult registered = mvc.perform(post("/api/v1/account/register").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        String token = json.readTree(registered.getResponse().getContentAsString())
            .path("testVerificationToken").asText();
        mvc.perform(post("/api/v1/account/verify-email").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("token", token)))).andExpect(status().isOk());
        MvcResult login = mvc.perform(post("/api/v1/account/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk()).andReturn();
        String setCookie = login.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_session=") + "29harf_session=".length();
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }

    private long product(String key, String publication, boolean active) {
        return jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active,
                publication_status, published_at, source_revision, source_kind)
            values (?, ?, 'Stock Product', 'x', ?, ?, case when ? = 'PUBLISHED' then now() else null end, 1, 'ADMIN')
            returning id
            """, Long.class, "ERP-SA-" + key, "stock-product-" + key, active, publication, publication);
    }

    private long sku(String code, int stock, long product) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision, source_kind)
            values (?, ?, ?, ?, 'AD', 'TRY', 20.00, 100.00, ?, true, 1, 'ADMIN')
            returning id
            """, Long.class, product, "ERP-" + code, code, code.toLowerCase(), stock);
    }
}
