package com.harf29.commerce.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.order.OrderService;
import com.harf29.commerce.payment.PaymentGateway.EventStatus;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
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
class PaymentIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String SECRET = "test-only-fake-webhook-secret-0123456789abcdef";
    static final String CSRF = "payment-test-csrf-token";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("payment.provider", () -> "fake");
        registry.add("payment.fake.webhook-secret", () -> SECRET);
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("cart.cookie-name", () -> "29harf_cart");
        registry.add("cart.cookie-secure", () -> "false");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("checkout.terms-version", () -> "terms-payment-test-v1");
        registry.add("order.reservation-ttl-minutes", () -> "15");
        registry.add("order.reservation-expiry.worker.initial-delay-ms", () -> "3600000");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderService orders;
    @Autowired PaymentGateway gateway;
    @Autowired PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanAndSeed() {
        jdbc.update("delete from payment_provider_events");
        jdbc.update("delete from payment_reconciliation_jobs");
        jdbc.update("delete from payment_attempts");
        jdbc.update("delete from inventory_reservations");
        jdbc.update("delete from commerce_order_events");
        jdbc.update("delete from commerce_shipments");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_accounts");
        jdbc.update("delete from search_index_outbox");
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
        seedProduct("PAY-SKU-1", "100.00", "10.000");
    }

    @Test
    void invalidSignatureIsRejectedAndNothingIsRecorded() throws Exception {
        Fixture f = fixture("sig@example.test");
        byte[] body = eventBody(f, "evt-bad-sig", "SUCCEEDED", f.amount().toPlainString(), "TRY");

        mvc.perform(webhook(body, "t=" + now() + ",v1=" + "0".repeat(64))).andExpect(status().isUnauthorized());
        mvc.perform(webhook(body, null)).andExpect(status().isUnauthorized());
        mvc.perform(webhook(body, fake().sign(body, now() - 3600))).andExpect(status().isUnauthorized());
        byte[] tampered = new String(body, StandardCharsets.UTF_8).replace("SUCCEEDED", "FAILED")
            .getBytes(StandardCharsets.UTF_8);
        mvc.perform(webhook(tampered, fake().sign(body, now()))).andExpect(status().isUnauthorized());

        assertThat(count("payment_provider_events")).isZero();
        assertThat(orderStatus(f.orderKey())).isEqualTo("AWAITING_PAYMENT");
        mvc.perform(post("/api/v1/payments/webhooks/unknown").contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isNotFound());
    }

    @Test
    void startIsOwnedIdempotentAndSuccessWebhookMarksPaidOnce() throws Exception {
        Fixture f = fixture("start@example.test");
        Session other = registerVerifyAndLogin("other@example.test", "OtherPass-12345");

        assertThat(readConfig().path("provider").asString()).isEqualTo("fake");
        mvc.perform(post("/api/v1/orders/" + f.orderKey() + "/payment").cookie(csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF))
            .andExpect(status().isUnauthorized());
        mvc.perform(startRequest(other, f.orderKey())).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/orders/" + f.orderKey() + "/payment").cookie(sessionCookie(f.session())))
            .andExpect(status().isForbidden());

        JsonNode first = readJson(mvc.perform(startRequest(f.session(), f.orderKey())).andExpect(status().isOk()).andReturn());
        JsonNode second = readJson(mvc.perform(startRequest(f.session(), f.orderKey())).andExpect(status().isOk()).andReturn());
        assertThat(second.path("paymentAttemptKey").asString()).isEqualTo(first.path("paymentAttemptKey").asString());
        assertThat(first.path("demo").asBoolean()).isTrue();
        assertThat(first.path("redirectUrl").asString()).startsWith("/odeme/demo?siparis=" + f.orderKey());
        assertThat(count("payment_attempts")).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select status from payment_attempts", String.class)).isEqualTo("PENDING_PROVIDER");

        // Browser-style return alone changes nothing.
        assertThat(orderStatus(f.orderKey())).isEqualTo("AWAITING_PAYMENT");

        byte[] body = eventBody(f, "evt-success-1", "SUCCEEDED", f.amount().toPlainString(), "TRY");
        mvc.perform(webhook(body, fake().sign(body, now()))).andExpect(status().isOk());
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("select status from inventory_reservations", String.class)).isEqualTo("CONSUMED");
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where sku_code='PAY-SKU-1'", BigDecimal.class))
            .isEqualByComparingTo("9");
        assertThat(jdbc.queryForObject("select status from payment_attempts", String.class)).isEqualTo("CAPTURED");

        // Replay of the same event: 2xx, flagged duplicate, no second effect, nothing re-stored.
        MvcResult replay = mvc.perform(webhook(body, fake().sign(body, now()))).andExpect(status().isOk()).andReturn();
        assertThat(readJson(replay).path("duplicate").asBoolean()).isTrue();
        assertThat(count("payment_provider_events")).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where sku_code='PAY-SKU-1'", BigDecimal.class))
            .isEqualByComparingTo("9");

        // A different event id for the same capture reference is an idempotent replay at the domain level.
        byte[] again = eventBody(f, "evt-success-2", "SUCCEEDED", f.amount().toPlainString(), "TRY");
        mvc.perform(webhook(again, fake().sign(again, now()))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where sku_code='PAY-SKU-1'", BigDecimal.class))
            .isEqualByComparingTo("9");
        assertThat(jdbc.queryForList("select outcome from payment_provider_events order by id", String.class))
            .containsExactly("CAPTURED", "CAPTURE_REPLAY");

        // Order cannot be started again once paid.
        mvc.perform(startRequest(f.session(), f.orderKey())).andExpect(status().isConflict());

        // Stored event rows carry only normalized fields plus a hash.
        assertThat(jdbc.queryForObject("select payload_hash from payment_provider_events where provider_event_id='evt-success-1'", String.class))
            .hasSize(64);
    }

    @Test
    void failureAndCancelKeepOrderOpenAndAllowANewAttempt() throws Exception {
        Fixture f = fixture("fail@example.test");
        String attempt1 = startAndKey(f);

        mvc.perform(demoRequest(f.session(), f.orderKey(), "FAILED")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select status from payment_attempts where attempt_key=?", String.class, attempt1))
            .isEqualTo("FAILED");
        assertThat(orderStatus(f.orderKey())).isEqualTo("AWAITING_PAYMENT");

        String attempt2 = startAndKey(f);
        assertThat(attempt2).isNotEqualTo(attempt1);
        assertThat(startAndKey(f)).isEqualTo(attempt2);
        mvc.perform(demoRequest(f.session(), f.orderKey(), "CANCELLED")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select status from payment_attempts where attempt_key=?", String.class, attempt2))
            .isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select reservation_expires_at > now() from commerce_orders", Boolean.class)).isTrue();

        String attempt3 = startAndKey(f);
        mvc.perform(demoRequest(f.session(), f.orderKey(), "SUCCEEDED")).andExpect(status().isOk());
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("select status from payment_attempts where attempt_key=?", String.class, attempt3))
            .isEqualTo("CAPTURED");
        assertThat(jdbc.queryForObject("select count(*) from payment_attempts", Long.class)).isEqualTo(3L);
    }

    @Test
    void amountMismatchGoesToReconciliationNeverPaid() throws Exception {
        Fixture f = fixture("mismatch@example.test");
        startAndKey(f);

        byte[] wrongAmount = eventBody(f, "evt-mismatch-1", "SUCCEEDED", "1.00", "TRY");
        mvc.perform(webhook(wrongAmount, fake().sign(wrongAmount, now()))).andExpect(status().isOk());

        assertThat(orderStatus(f.orderKey())).isEqualTo("PAYMENT_REVIEW");
        assertThat(jdbc.queryForObject("select status from payment_attempts", String.class)).isNotEqualTo("CAPTURED");
        assertThat(jdbc.queryForObject("select reason from payment_reconciliation_jobs", String.class))
            .isEqualTo(PaymentWebhookService.REASON_AMOUNT_MISMATCH);
        assertThat(jdbc.queryForObject("select status from inventory_reservations", String.class)).isEqualTo("EXPIRED");

        Fixture g = fixture("currency@example.test");
        startAndKey(g);
        byte[] wrongCurrency = eventBody(g, "evt-mismatch-2", "SUCCEEDED", g.amount().toPlainString(), "USD");
        mvc.perform(webhook(wrongCurrency, fake().sign(wrongCurrency, now()))).andExpect(status().isOk());
        assertThat(orderStatus(g.orderKey())).isEqualTo("PAYMENT_REVIEW");
    }

    @Test
    void lateCaptureIsVisibleInAdminApiAndResolveAndRetryAreAuditedWithRoleChecks() throws Exception {
        Fixture f = fixture("late@example.test");
        startAndKey(f);
        backdateReservation(f.orderKey());

        mvc.perform(demoRequest(f.session(), f.orderKey(), "SUCCEEDED")).andExpect(status().isOk());
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAYMENT_REVIEW");

        seedStaff("admin-pay@example.test", "AdminPayPass-123", "ADMIN");
        seedStaff("manager-pay@example.test", "ManagerPayPass-123", "MANAGEMENT");
        seedStaff("support-pay@example.test", "SupportPayPass-123", "SUPPORT");
        seedStaff("content-pay@example.test", "ContentPayPass-123", "CONTENT");
        Cookie admin = staffLogin("admin-pay@example.test", "AdminPayPass-123");
        Cookie manager = staffLogin("manager-pay@example.test", "ManagerPayPass-123");
        Cookie support = staffLogin("support-pay@example.test", "SupportPayPass-123");
        Cookie content = staffLogin("content-pay@example.test", "ContentPayPass-123");

        String base = "/api/v1/admin/payments/reconciliation";
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).cookie(content)).andExpect(status().isForbidden());
        mvc.perform(get(base).cookie(sessionCookie(f.session()))).andExpect(status().isUnauthorized());

        for (Cookie reader : List.of(admin, manager, support)) {
            JsonNode list = readJson(mvc.perform(get(base).cookie(reader)).andExpect(status().isOk()).andReturn());
            assertThat(list.path("items")).hasSize(1);
            assertThat(list.path("items").get(0).path("orderKey").asString()).isEqualTo(f.orderKey());
            assertThat(list.path("items").get(0).path("orderStatus").asString()).isEqualTo("PAYMENT_REVIEW");
            assertThat(list.path("items").get(0).path("reason").asString()).isEqualTo("LATE_PAYMENT_AFTER_RESERVATION_EXPIRY");
        }
        JsonNode detail = readJson(mvc.perform(get(base + "/" + f.orderKey()).cookie(support)).andExpect(status().isOk()).andReturn());
        assertThat(detail.path("attempts")).hasSize(1);
        assertThat(detail.path("attempts").get(0).path("status").asString()).isEqualTo("LATE_CAPTURED");
        assertThat(detail.path("events")).hasSize(1);
        assertThat(detail.path("events").get(0).path("outcome").asString()).isEqualTo("LATE_CAPTURE_REVIEW");
        assertThat(detail.path("jobs")).hasSize(1);
        assertThat(detail.toString()).doesNotContain("shipping").doesNotContain("addressLine");
        mvc.perform(get(base + "/ord_missing").cookie(admin)).andExpect(status().isNotFound());

        // Write actions: SUPPORT forbidden, CSRF required, note mandatory.
        mvc.perform(postJson(base + "/" + f.orderKey() + "/retry", support, Map.of())).andExpect(status().isForbidden());
        mvc.perform(postJson(base + "/" + f.orderKey() + "/resolve", support, Map.of("note", "deneme notu uzun"))).andExpect(status().isForbidden());
        mvc.perform(post(base + "/" + f.orderKey() + "/retry").cookie(admin)).andExpect(status().isForbidden());
        mvc.perform(postJson(base + "/" + f.orderKey() + "/resolve", admin, Map.of())).andExpect(status().isBadRequest());
        mvc.perform(postJson(base + "/" + f.orderKey() + "/resolve", admin, Map.of("note", "  kısa"))).andExpect(status().isBadRequest());

        // Retry re-queries the gateway; the late capture stays idempotent and the order stays in review.
        JsonNode retry = readJson(mvc.perform(postJson(base + "/" + f.orderKey() + "/retry", manager, Map.of()))
            .andExpect(status().isOk()).andReturn());
        assertThat(retry.path("providerStatus").asString()).isEqualTo("SUCCEEDED");
        assertThat(retry.path("orderStatus").asString()).isEqualTo("PAYMENT_REVIEW");
        JsonNode retryAgain = readJson(mvc.perform(postJson(base + "/" + f.orderKey() + "/retry", manager, Map.of()))
            .andExpect(status().isOk()).andReturn());
        assertThat(retryAgain.path("outcome").asString()).isEqualTo("DUPLICATE");
        assertThat(jdbc.queryForObject("select count(*) from payment_provider_events where source='ADMIN_REQUERY'", Long.class))
            .isEqualTo(1L);

        mvc.perform(postJson(base + "/" + f.orderKey() + "/resolve", admin,
            Map.of("note", "Müşteriye iade yapıldı, dekont no kayıtta."))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select status from payment_reconciliation_jobs", String.class)).isEqualTo("DONE");
        assertThat(jdbc.queryForObject("select resolution_note from payment_reconciliation_jobs", String.class))
            .contains("iade yapıldı");
        assertThat(readJson(mvc.perform(get(base).cookie(admin)).andReturn()).path("items")).isEmpty();
        assertThat(readJson(mvc.perform(get(base + "?state=resolved").cookie(admin)).andReturn()).path("items")).hasSize(1);
        mvc.perform(postJson(base + "/" + f.orderKey() + "/resolve", admin, Map.of("note", "ikinci kez çözüm notu")))
            .andExpect(status().isConflict());

        assertThat(jdbc.queryForList(
            "select action from staff_audit_events where target_type='PAYMENT_RECONCILIATION' order by id", String.class))
            .containsExactly("PAYMENT_RECONCILIATION_RETRY", "PAYMENT_RECONCILIATION_RETRY", "PAYMENT_RECONCILIATION_RESOLVE");
        for (String metadata : jdbc.queryForList("select metadata::text from staff_audit_events", String.class)) {
            assertThat(metadata).doesNotContain(SECRET);
        }
    }

    @Test
    void retryRecoversALostWebhookViaGatewayStatusQuery() throws Exception {
        Fixture f = fixture("lost@example.test");
        String attemptKey = startAndKey(f);
        String sessionRef = jdbc.queryForObject("select provider_attempt_id from payment_attempts", String.class);
        fake().recordOutcome(sessionRef, f.orderKey(), attemptKey, f.amount(), "TRY", EventStatus.SUCCEEDED);
        assertThat(orderStatus(f.orderKey())).isEqualTo("AWAITING_PAYMENT");

        seedStaff("recover-admin@example.test", "RecoverPass-12345", "ADMIN");
        Cookie admin = staffLogin("recover-admin@example.test", "RecoverPass-12345");
        JsonNode retry = readJson(mvc.perform(postJson(
            "/api/v1/admin/payments/reconciliation/" + f.orderKey() + "/retry", admin, Map.of()
        )).andExpect(status().isOk()).andReturn());
        assertThat(retry.path("outcome").asString()).isEqualTo("CAPTURED");
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAID");
    }

    @Test
    void duplicateCaptureWithDifferentReferenceIsReviewedNotDoubleApplied() throws Exception {
        Fixture f = fixture("double@example.test");
        startAndKey(f);
        byte[] first = eventBody(f, "evt-double-1", "SUCCEEDED", f.amount().toPlainString(), "TRY");
        mvc.perform(webhook(first, fake().sign(first, now()))).andExpect(status().isOk());

        Map<String, Object> other = new LinkedHashMap<>();
        other.put("eventId", "evt-double-2");
        other.put("paymentReference", "fakepay_other_reference");
        other.put("orderKey", f.orderKey());
        other.put("attemptKey", jdbc.queryForObject("select attempt_key from payment_attempts", String.class));
        other.put("amount", f.amount().toPlainString());
        other.put("currency", "TRY");
        other.put("status", "SUCCEEDED");
        byte[] second = json.writeValueAsBytes(other);
        mvc.perform(webhook(second, fake().sign(second, now()))).andExpect(status().isOk());

        assertThat(orderStatus(f.orderKey())).isEqualTo("PAID");
        assertThat(jdbc.queryForObject("select reason from payment_reconciliation_jobs", String.class))
            .isEqualTo(PaymentWebhookService.REASON_DUPLICATE_CAPTURE);
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where sku_code='PAY-SKU-1'", BigDecimal.class))
            .isEqualByComparingTo("9");
    }

    @Test
    void unknownAttemptIsAcknowledgedWithoutEffect() throws Exception {
        Fixture f = fixture("unknown@example.test");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", "evt-unknown-1");
        body.put("paymentReference", "fakepay_x");
        body.put("orderKey", f.orderKey());
        body.put("attemptKey", "pay_does_not_exist");
        body.put("amount", "10.00");
        body.put("currency", "TRY");
        body.put("status", "SUCCEEDED");
        byte[] bytes = json.writeValueAsBytes(body);
        mvc.perform(webhook(bytes, fake().sign(bytes, now()))).andExpect(status().isOk());
        assertThat(orderStatus(f.orderKey())).isEqualTo("AWAITING_PAYMENT");
        assertThat(jdbc.queryForObject("select outcome from payment_provider_events", String.class))
            .isEqualTo("IGNORED_UNKNOWN_ATTEMPT");
    }

    // ---------------------------------------------------------------- helpers

    private FakePaymentGateway fake() {
        return (FakePaymentGateway) gateway;
    }

    private long now() {
        return System.currentTimeMillis() / 1000;
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    private String orderStatus(String orderKey) {
        return jdbc.queryForObject("select status from commerce_orders where order_key = ?", String.class, orderKey);
    }

    private void backdateReservation(String orderKey) {
        jdbc.update("""
            update inventory_reservations set expires_at = now() - interval '1 minute'
            where order_id = (select id from commerce_orders where order_key = ?)
            """, orderKey);
        jdbc.update("update commerce_orders set reservation_expires_at = now() - interval '1 minute' where order_key = ?", orderKey);
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode readConfig() throws Exception {
        return readJson(mvc.perform(get("/api/v1/payments/config")).andExpect(status().isOk()).andReturn());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder webhook(byte[] body, String signature) {
        var request = post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(body);
        if (signature != null) request.header(FakePaymentGateway.SIGNATURE_HEADER, signature);
        return request;
    }

    private byte[] eventBody(Fixture f, String eventId, String status, String amount, String currency) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", eventId);
        body.put("paymentReference", "fakepay_" + attemptKeyOf(f));
        body.put("orderKey", f.orderKey());
        body.put("attemptKey", attemptKeyOf(f));
        body.put("amount", amount);
        body.put("currency", currency);
        body.put("status", status);
        return json.writeValueAsBytes(body);
    }

    private String attemptKeyOf(Fixture f) {
        return jdbc.queryForObject("""
            select attempt_key from payment_attempts
            where order_id = (select id from commerce_orders where order_key = ?)
            order by attempt_no desc limit 1
            """, String.class, f.orderKey());
    }

    private String startAndKey(Fixture f) throws Exception {
        return readJson(mvc.perform(startRequest(f.session(), f.orderKey())).andExpect(status().isOk()).andReturn())
            .path("paymentAttemptKey").asString();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder startRequest(Session s, String orderKey) {
        return post("/api/v1/orders/" + orderKey + "/payment")
            .cookie(sessionCookie(s), csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder demoRequest(Session s, String orderKey, String outcome) throws Exception {
        return post("/api/v1/orders/" + orderKey + "/payment/demo-outcome")
            .cookie(sessionCookie(s), csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("outcome", outcome)));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder postJson(String url, Cookie staff, Object body) throws Exception {
        return post(url).cookie(staff, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private void seedStaff(String email, String password, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode(password));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
    }

    private Cookie staffLogin(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return new Cookie("29harf_staff", cookieValue(result, "29harf_staff"));
    }

    private Fixture fixture(String email) throws Exception {
        Session session = registerVerifyAndLogin(email, "PayTestPass-12345");
        long accountId = jdbc.queryForObject("select id from customer_accounts where email = ?", Long.class, email);
        long addressId = createAddress(session);
        mvc.perform(post("/api/v1/cart/items").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("skuCode", "PAY-SKU-1", "quantity", 1)))).andExpect(status().isOk());
        mvc.perform(put("/api/v1/checkout/addresses").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("shippingAddressId", addressId, "billingAddressId", addressId))))
            .andExpect(status().isOk());
        Map<String, Object> delivery = new LinkedHashMap<>();
        delivery.put("shippingMethod", "STANDARD");
        delivery.put("couponCode", null);
        mvc.perform(put("/api/v1/checkout/delivery").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(delivery))).andExpect(status().isOk());
        mvc.perform(post("/api/v1/checkout/terms").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("termsVersion", "terms-payment-test-v1", "accepted", true))))
            .andExpect(status().isOk());
        var prepared = orders.prepare(accountId, "pay-test-" + UUID.randomUUID());
        return new Fixture(prepared.orderKey(), prepared.grandTotal(), session);
    }

    private long createAddress(Session session) throws Exception {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("label", "Ev");
        address.put("recipientName", "Ödeme Test Kullanıcı");
        address.put("phone", "+90 555 000 1414");
        address.put("addressLine1", "Ödeme Mahallesi 14");
        address.put("addressLine2", null);
        address.put("district", "Konak");
        address.put("city", "İzmir");
        address.put("postalCode", "35000");
        address.put("defaultShipping", true);
        address.put("defaultBilling", true);
        MvcResult created = mvc.perform(post("/api/v1/account/addresses").cookie(sessionCookie(session), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(address))).andExpect(status().isCreated()).andReturn();
        return readJson(created).path("id").asLong();
    }

    private Session registerVerifyAndLogin(String email, String password) throws Exception {
        MvcResult registered = mvc.perform(post("/api/v1/account/register").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isCreated()).andReturn();
        String verification = readJson(registered).path("testVerificationToken").asString();
        mvc.perform(post("/api/v1/account/verify-email").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("token", verification)))).andExpect(status().isOk());
        MvcResult login = mvc.perform(post("/api/v1/account/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return new Session(cookieValue(login, "29harf_session"));
    }

    private String cookieValue(MvcResult result, String name) {
        for (String header : result.getResponse().getHeaders("Set-Cookie")) {
            if (header.startsWith(name + "=")) {
                int end = header.indexOf(';');
                return header.substring(name.length() + 1, end < 0 ? header.length() : end);
            }
        }
        throw new AssertionError("cookie missing: " + name);
    }

    private Cookie sessionCookie(Session session) {
        return new Cookie("29harf_session", session.token());
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private void seedProduct(String skuCode, String price, String stock) {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('pay-brand', 'Pay Brand', 'ERP-PAY-BRAND') returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('pay-category', 'Pay Category', 1, true) returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision
            )
            values ('ERP-PAY-P-1', 'pay-product', ?, 'Pay Product', 'Payment integration test',
                    true, 'PUBLISHED', now() - interval '1 minute', 1)
            returning id
            """, Long.class, brand);
        jdbc.update("insert into catalog_product_categories(product_id, category_id, sort_order, is_primary) values (?, ?, 0, true)", product, category);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (?, 'ERP-PAY-SKU-1', ?, 'default', '8690000014001', 'AD', 'TRY', 20.00, ?, ?, true, 1)
            """, product, skuCode, new BigDecimal(price), new BigDecimal(stock));
    }

    private record Fixture(String orderKey, BigDecimal amount, Session session) {}
    private record Session(String token) {}
}
