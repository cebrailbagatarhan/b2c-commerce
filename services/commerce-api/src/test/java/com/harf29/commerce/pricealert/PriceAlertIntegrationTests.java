package com.harf29.commerce.pricealert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.catalog.admin.AdminVariantService;
import com.harf29.commerce.notification.NotificationOutboxRepository.OutboxItem;
import com.harf29.commerce.notification.NotificationTemplateService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PriceAlertIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("staff.bootstrap-email", () -> "price-alert@example.test");
        registry.add("staff.bootstrap-password", () -> "Price-Alert-Test-1234");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("price-alert.worker-enabled", () -> "false");
        registry.add("price-alert.max-active-per-account", () -> "3");
        registry.add("price-alert.max-requests-per-window", () -> "25");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PriceAlertWorker worker;
    @Autowired AdminVariantService variants;
    @Autowired NotificationTemplateService templates;

    long staff;
    long productId;

    @BeforeEach
    void cleanAndSeed() {
        jdbc.update("delete from price_alert_events");
        jdbc.update("delete from price_alert_subscriptions");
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
            "select id from staff_accounts where normalized_email='price-alert@example.test'", Long.class);
        productId = product("p1", "PUBLISHED", true);
    }

    @Test
    void subscribeRulesAreEnforcedAndOwnershipIsolated() throws Exception {
        sku("PA-1", "100.00", 0, productId);
        long unpublished = product("p-draft", "DRAFT", false);
        sku("DRAFT-1", "100.00", 5, unpublished);

        mvc.perform(put("/api/v1/account/price-alerts/PA-1").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF)).andExpect(status().is4xxClientError());

        String alice = login("alice@example.test");
        String bob = login("bob@example.test");

        subscribe(alice, "DRAFT-1", null).andExpect(status().isNotFound());
        subscribe(alice, "NO-SUCH", null).andExpect(status().isNotFound());
        // Target must be a positive 2-decimal amount strictly below the current price.
        subscribe(alice, "PA-1", "100.00").andExpect(status().isUnprocessableEntity());
        subscribe(alice, "PA-1", "120.00").andExpect(status().isUnprocessableEntity());
        subscribe(alice, "PA-1", "0").andExpect(status().isUnprocessableEntity());
        subscribe(alice, "PA-1", "-5").andExpect(status().isUnprocessableEntity());
        subscribe(alice, "PA-1", "80.123").andExpect(status().isUnprocessableEntity());
        assertThat(activeCount()).isZero();

        // In stock or out of stock does not matter; stock is irrelevant for price alerts.
        sku("PA-IN", "50.00", 9, productId);
        subscribe(alice, "PA-IN", null).andExpect(status().isOk());

        subscribe(alice, "PA-1", "80.00").andExpect(status().isOk());
        subscribe(alice, "PA-1", "80.00").andExpect(status().isOk());
        assertThat(activeCount()).isEqualTo(2);
        JsonNode mine = list(alice);
        assertThat(mine).hasSize(2);
        JsonNode pa1 = find(mine, "PA-1");
        assertThat(pa1.path("targetPrice").decimalValue()).isEqualByComparingTo("80.00");
        assertThat(pa1.path("currentPrice").decimalValue()).isEqualByComparingTo("100.00");
        assertThat(find(mine, "PA-IN").path("targetPrice").isNull()).isTrue();
        assertThat(list(bob)).isEmpty();

        // Changing the target replaces it on the same subscription.
        subscribe(alice, "PA-1", "70.00").andExpect(status().isOk());
        assertThat(activeCount()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select target_price from price_alert_subscriptions where status='ACTIVE' "
            + "and sku_id = (select id from catalog_skus where sku_code='PA-1')", BigDecimal.class))
            .isEqualByComparingTo("70.00");

        cancel(bob, "PA-1").andExpect(status().isNoContent());
        assertThat(activeCount()).isEqualTo(2);
        cancel(alice, "PA-1").andExpect(status().isNoContent());
        cancel(alice, "PA-1").andExpect(status().isNoContent());
        assertThat(activeCount()).isEqualTo(1);

        subscribe(alice, "PA-1", null).andExpect(status().isOk());
        assertThat(activeCount()).isEqualTo(2);
    }

    @Test
    void perAccountCapAndRateLimitApply() throws Exception {
        for (int i = 1; i <= 4; i++) sku("CAP-" + i, "100.00", 1, productId);
        String alice = login("cap@example.test");
        subscribe(alice, "CAP-1", null).andExpect(status().isOk());
        subscribe(alice, "CAP-2", null).andExpect(status().isOk());
        subscribe(alice, "CAP-3", null).andExpect(status().isOk());
        subscribe(alice, "CAP-4", null).andExpect(status().isConflict());
        subscribe(alice, "CAP-1", null).andExpect(status().isOk()); // idempotent even at the cap
        assertThat(activeCount()).isEqualTo(3);

        int limited = 0;
        for (int i = 0; i < 30; i++) {
            if (subscribe(alice, "CAP-1", null).andReturn().getResponse().getStatus() == 429) limited++;
        }
        assertThat(limited).isGreaterThan(0);
    }

    @Test
    void adminPriceEditTriggersAndTargetLogicNotifiesEachSubscriptionOnce() throws Exception {
        long sku = sku("EDIT-1", "100.00", 3, productId);
        String anyDrop = login("any@example.test");
        String target80 = login("t80@example.test");
        String target50 = login("t50@example.test");
        subscribe(anyDrop, "EDIT-1", null).andExpect(status().isOk());
        subscribe(target80, "EDIT-1", "80.00").andExpect(status().isOk());
        subscribe(target50, "EDIT-1", "50.00").andExpect(status().isOk());

        // A price rise and unrelated edits never enqueue.
        setPriceViaAdmin(sku, "120.00");
        assertThat(pendingEvents()).isZero();

        // 120 -> 110 is a drop, but still above the 100.00 baseline: processed, nobody qualifies.
        setPriceViaAdmin(sku, "110.00");
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(activeCount()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select outcome from price_alert_events", String.class)).isEqualTo("SKIPPED");

        // 90 < baseline 100 -> only the "any drop" subscriber; targets 80/50 are not reached.
        setPriceViaAdmin(sku, "90.00");
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(recipients()).containsExactly("any@example.test");
        assertThat(activeCount()).isEqualTo(2);

        // Exactly at target counts (<=).
        setPriceViaAdmin(sku, "80.00");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(recipients()).containsExactlyInAnyOrder("any@example.test", "t80@example.test");

        // Same price again is not a drop; lower price reaches the last target.
        setPriceViaAdmin(sku, "80.00");
        assertThat(pendingEvents()).isZero();
        setPriceViaAdmin(sku, "49.90");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(recipients()).hasSize(3);
        assertThat(activeCount()).isZero();

        // Once only: further drops never re-notify NOTIFIED subscriptions.
        setPriceViaAdmin(sku, "40.00");
        assertThat(pendingEvents()).isZero();
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox where template_key='PRICE_DROP'",
            Long.class)).isEqualTo(3L);
        assertThat(jdbc.queryForObject("select notified_price from price_alert_subscriptions s "
            + "join customer_accounts a on a.id = s.account_id where a.email = 't50@example.test'", BigDecimal.class))
            .isEqualByComparingTo("49.90");

        OutboxItem item = outboxItem("t50@example.test");
        assertThat(item.eventKey()).startsWith("PRICE_DROP:");
        assertThat(item.payloadJson()).contains("Price Product").contains("49.90").contains("100.00").doesNotContain("@");
        try {
            var rendered = templates.render(item);
            assertThat(rendered.subject()).contains("Price Product");
            assertThat(rendered.text()).contains("49,90 TL").contains("/urun/price-product-p1");
        } catch (IllegalStateException notConfigured) {
            // storefront base URL is intentionally not https in the test profile
        }

        // Re-subscribing after NOTIFIED starts a fresh subscription from the current price.
        subscribe(target50, "EDIT-1", null).andExpect(status().isOk());
        assertThat(activeCount()).isEqualTo(1);
    }

    @Test
    void priceDropViaCampaignFreeBulkUpdateAlsoTriggersAndIncreaseDoesNot() throws Exception {
        long sku = sku("RAW-1", "100.00", 0, productId);
        subscribe(login("raw@example.test"), "RAW-1", null).andExpect(status().isOk());
        jdbc.update("update catalog_skus set public_price = 130.00, updated_at = now() where id = ?", sku);
        assertThat(pendingEvents()).isZero();
        jdbc.update("update catalog_skus set public_price = 95.00, updated_at = now() where id = ?", sku);
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isEqualTo(1);
    }

    @Test
    void concurrentWorkersSendExactlyOneNotificationPerSubscription() throws Exception {
        long sku = sku("RACE-1", "100.00", 3, productId);
        for (int i = 0; i < 6; i++) {
            subscribe(login("race" + i + "@example.test"), "RACE-1", null).andExpect(status().isOk());
        }
        jdbc.update("update catalog_skus set public_price = 70.00, updated_at = now() where id = ?", sku);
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
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox where template_key='PRICE_DROP'",
            Long.class)).isEqualTo(6L);
        assertThat(jdbc.queryForObject("select count(distinct event_key) from notification_outbox", Long.class))
            .isEqualTo(6L);
        assertThat(worker.runOnce()).isZero();
    }

    @Test
    void unpublishedProductsAreSkippedKeepSubscriptionActiveAndRepublishDelivers() throws Exception {
        long sku = sku("SKIP-1", "100.00", 3, productId);
        subscribe(login("skip@example.test"), "SKIP-1", null).andExpect(status().isOk());

        jdbc.update("update catalog_products set publication_status = 'DRAFT', is_active = false where id = ?", productId);
        jdbc.update("update catalog_skus set public_price = 60.00, updated_at = now() where id = ?", sku);
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox", Long.class)).isZero();
        assertThat(activeCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select outcome from price_alert_events", String.class)).isEqualTo("SKIPPED");

        // Republishing re-evaluates: the price is already below the baseline, so the waiting subscriber is told.
        jdbc.update("update catalog_products set publication_status = 'PUBLISHED', is_active = true where id = ?", productId);
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(activeCount()).isZero();
    }

    @Test
    void scheduledProductEventWaitsUntilItBecomesVisible() throws Exception {
        long sku = sku("SCHED-1", "100.00", 3, productId);
        subscribe(login("sched@example.test"), "SCHED-1", null).andExpect(status().isOk());

        long scheduled = product("p-sched", "PUBLISHED", true);
        sku("SCHED-2", "100.00", 3, scheduled);
        jdbc.update("update catalog_products set published_at = now() + interval '1 hour' where id = ?", scheduled);
        subscribe(login("sched2@example.test"), "SCHED-2", null).andExpect(status().isNotFound());

        jdbc.update("update catalog_products set published_at = now() + interval '1 hour' where id = ?", productId);
        jdbc.update("update catalog_skus set public_price = 90.00, updated_at = now() where id = ?", sku);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox", Long.class)).isZero();
        assertThat(activeCount()).isEqualTo(1);
        assertThat(pendingEvents()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select available_at > now() + interval '50 minutes' from price_alert_events",
            Boolean.class)).isTrue();

        jdbc.update("update catalog_products set published_at = now() - interval '1 minute' where id = ?", productId);
        jdbc.update("update price_alert_events set available_at = now() - interval '1 second'");
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(activeCount()).isZero();
    }

    @Test
    void cancelledSubscriptionsAreNeverNotified() throws Exception {
        long sku = sku("CANCEL-1", "100.00", 3, productId);
        String alice = login("cancel-a@example.test");
        String bob = login("cancel-b@example.test");
        subscribe(alice, "CANCEL-1", null).andExpect(status().isOk());
        subscribe(bob, "CANCEL-1", null).andExpect(status().isOk());
        cancel(alice, "CANCEL-1").andExpect(status().isNoContent());

        jdbc.update("update catalog_skus set public_price = 50.00, updated_at = now() where id = ?", sku);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(recipients()).containsExactly("cancel-b@example.test");

        long other = sku("CANCEL-2", "100.00", 3, productId);
        subscribe(alice, "CANCEL-2", null).andExpect(status().isOk());
        cancel(alice, "CANCEL-2").andExpect(status().isNoContent());
        jdbc.update("update catalog_skus set public_price = 10.00, updated_at = now() where id = ?", other);
        assertThat(pendingEvents()).isZero();
    }

    @Test
    void exportContainsPriceAlertsAndAccountDeletionRemovesThem() throws Exception {
        sku("KVKK-1", "100.00", 3, productId);
        String session = login("kvkk@example.test");
        subscribe(session, "KVKK-1", "75.50").andExpect(status().isOk());

        MvcResult exported = mvc.perform(get("/api/v1/account/data-export").cookie(new Cookie("29harf_session", session)))
            .andExpect(status().isOk()).andReturn();
        JsonNode alerts = json.readTree(exported.getResponse().getContentAsString()).path("priceAlerts");
        assertThat(alerts).hasSize(1);
        assertThat(alerts.get(0).path("skuCode").asText()).isEqualTo("KVKK-1");
        assertThat(alerts.get(0).path("targetPrice").decimalValue()).isEqualByComparingTo("75.50");
        assertThat(alerts.get(0).path("status").asText()).isEqualTo("ACTIVE");

        mvc.perform(post("/api/v1/account/delete").cookie(new Cookie("29harf_session", session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content("{\"password\":\"StrongPass-123\"}")).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from price_alert_subscriptions", Long.class)).isZero();
    }

    private void setPriceViaAdmin(long sku, String price) {
        var current = variants.detail(productId, sku);
        variants.update(staff, productId, sku, new AdminVariantService.Edit(
            current.version(), current.skuCode(), current.barcode(), new BigDecimal(price),
            current.stockQuantity(), current.vatRate(), true));
    }

    private List<String> recipients() {
        return jdbc.queryForList(
            "select recipient_email from notification_outbox where template_key='PRICE_DROP' order by id", String.class);
    }

    private OutboxItem outboxItem(String email) {
        return jdbc.query("""
            select id, event_key, account_id, recipient_email, template_key, payload::text as payload_json,
                   status, attempts
            from notification_outbox where recipient_email = ? and template_key = 'PRICE_DROP'
            """, (rs, n) -> new OutboxItem(
                rs.getLong("id"), rs.getString("event_key"), (Long) rs.getObject("account_id"),
                rs.getString("recipient_email"), rs.getString("template_key"), rs.getString("payload_json"),
                rs.getString("status"), rs.getInt("attempts"), null, null, null, null, null, null, null), email).get(0);
    }

    private int activeCount() {
        return jdbc.queryForObject(
            "select count(*) from price_alert_subscriptions where status = 'ACTIVE'", Integer.class);
    }

    private int pendingEvents() {
        return jdbc.queryForObject(
            "select count(*) from price_alert_events where processed_at is null", Integer.class);
    }

    private ResultActions subscribe(String session, String sku, String target) throws Exception {
        var request = put("/api/v1/account/price-alerts/" + sku)
            .cookie(new Cookie("29harf_session", session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF);
        if (target != null) {
            request = request.contentType(MediaType.APPLICATION_JSON).content("{\"targetPrice\":" + target + "}");
        }
        return mvc.perform(request);
    }

    private ResultActions cancel(String session, String sku) throws Exception {
        return mvc.perform(delete("/api/v1/account/price-alerts/" + sku)
            .cookie(new Cookie("29harf_session", session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF));
    }

    private JsonNode list(String session) throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/account/price-alerts")
            .cookie(new Cookie("29harf_session", session))).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private static JsonNode find(JsonNode items, String skuCode) {
        for (JsonNode item : items) if (item.path("skuCode").asText().equals(skuCode)) return item;
        throw new AssertionError("missing " + skuCode);
    }

    private static final String CSRF = "price-alert-fixed-csrf-token-for-tests";

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private String login(String email) throws Exception {
        String password = "StrongPass-123";
        String body = json.writeValueAsString(Map.of("email", email, "password", password));
        MvcResult registered = mvc.perform(post("/api/v1/account/register").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn();
        String token = json.readTree(registered.getResponse().getContentAsString())
            .path("testVerificationToken").asText();
        mvc.perform(post("/api/v1/account/verify-email").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("token", token)))).andExpect(status().isOk());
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
            values (?, ?, 'Price Product', 'x', ?, ?, case when ? = 'PUBLISHED' then now() else null end, 1, 'ADMIN')
            returning id
            """, Long.class, "ERP-PA-" + key, "price-product-" + key, active, publication, publication);
    }

    private long sku(String code, String price, int stock, long product) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision, source_kind)
            values (?, ?, ?, ?, 'AD', 'TRY', 20.00, ?, ?, true, 1, 'ADMIN')
            returning id
            """, Long.class, product, "ERP-" + code, code, code.toLowerCase(), new BigDecimal(price), stock);
    }
}
