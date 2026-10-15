package com.harf29.commerce.orderexport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.order.OrderService;
import com.harf29.commerce.orderexport.FakeOrderExportGateway.Step;
import com.harf29.commerce.payment.FakePaymentGateway;
import com.harf29.commerce.payment.PaymentGateway;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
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
import org.springframework.dao.DataIntegrityViolationException;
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
class OrderExportIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String SECRET = "test-only-fake-webhook-secret-0123456789abcdef";
    static final String CSRF = "order-export-test-csrf-token";
    static final String PASSWORD = "PayTestPass-12345";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("payment.provider", () -> "fake");
        registry.add("payment.fake.webhook-secret", () -> SECRET);
        registry.add("order-export.provider", () -> "fake");
        registry.add("order-export.worker-enabled", () -> "false");
        registry.add("order-export.max-attempts", () -> "3");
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
    @Autowired OrderExportGateway exportGateway;
    @Autowired OrderExportWorker worker;
    @Autowired OrderExportService exportService;
    @Autowired OrderExportProperties exportProperties;
    @Autowired PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanAndSeed() {
        fakeErp().reset();
        jdbc.update("delete from order_export_jobs");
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

    // ---- enqueue ---------------------------------------------------------

    @Test
    void paidOrderGetsExactlyOneJobAndReplaysDoNotAddAnother() throws Exception {
        Fixture unpaid = fixture("exp-unpaid@example.test");
        assertThat(count("order_export_jobs")).isZero();

        Fixture f = payOrder("exp-one@example.test");
        assertThat(count("order_export_jobs")).isEqualTo(1L);
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs");
        assertThat(job.get("status")).isEqualTo("PENDING");
        assertThat(job.get("attempts")).isEqualTo(0);
        assertThat(job.get("external_key")).isEqualTo("b2c:" + f.orderKey());
        assertThat(job.get("outcome_unknown")).isEqualTo(false);

        // Replayed capture (different event id, same capture reference) and a direct re-enqueue.
        byte[] again = eventBody(f, "evt-replay-2", "SUCCEEDED", f.amount().toPlainString(), "TRY");
        mvc.perform(webhook(again, fake().sign(again, now()))).andExpect(status().isOk());
        long orderId = jdbc.queryForObject("select id from commerce_orders where order_key = ?", Long.class, f.orderKey());
        assertThat(exportService.enqueueIfPaid(orderId)).isFalse();
        assertThat(count("order_export_jobs")).isEqualTo(1L);
        assertThat(orderStatus(unpaid.orderKey())).isEqualTo("AWAITING_PAYMENT");
        assertThat(exportService.enqueueIfPaid(
            jdbc.queryForObject("select id from commerce_orders where order_key = ?", Long.class, unpaid.orderKey()))).isFalse();
    }

    @Test
    void paymentReviewOrderIsNotExportedUntilItIsActuallyPaid() throws Exception {
        Fixture f = fixture("exp-review@example.test");
        startAndKey(f);
        backdateReservation(f.orderKey());
        mvc.perform(demoRequest(f.session(), f.orderKey(), "SUCCEEDED")).andExpect(status().isOk());
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAYMENT_REVIEW");
        assertThat(count("order_export_jobs")).isZero();

        seedStaff("admin-exp-review@example.test", "AdminExpPass-123", "ADMIN");
        Cookie admin = staffLogin("admin-exp-review@example.test", "AdminExpPass-123");
        mvc.perform(postJson("/api/v1/admin/payments/reconciliation/" + f.orderKey() + "/resolve", admin,
            Map.of("note", "Müşteriye iade yapıldı, dekont kayıtta."))).andExpect(status().isOk());
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAYMENT_REVIEW");
        assertThat(count("order_export_jobs")).isZero();
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeErp().exportCalls()).isZero();
        long orderId = jdbc.queryForObject("select id from commerce_orders where order_key = ?", Long.class, f.orderKey());
        assertThat(exportService.enqueueIfPaid(orderId)).isFalse();
    }

    // ---- worker ----------------------------------------------------------

    @Test
    void workerExportsFromSnapshotsAndIsIdempotent() throws Exception {
        Fixture f = payOrder("exp-ok@example.test");
        BigDecimal snapshotUnit = jdbc.queryForObject("select unit_gross from commerce_order_lines", BigDecimal.class);
        jdbc.update("update catalog_skus set public_price = 999.00 where sku_code = 'PAY-SKU-1'");
        jdbc.update("update catalog_products set name = 'Renamed live product'");

        assertThat(worker.runOnce()).isEqualTo(1);
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs");
        assertThat(job.get("status")).isEqualTo("EXPORTED");
        assertThat(job.get("erp_document_ref")).isEqualTo("FAKE-DOC-b2c:" + f.orderKey());
        assertThat(job.get("export_method")).isEqualTo("AUTOMATIC");
        assertThat(job.get("attempts")).isEqualTo(1);
        assertThat(job.get("last_error")).isNull();

        var payload = fakeErp().lastPayload();
        assertThat(payload.externalKey()).isEqualTo("b2c:" + f.orderKey());
        assertThat(payload.grandTotal()).isEqualByComparingTo(f.amount());
        assertThat(payload.lines()).hasSize(1);
        assertThat(payload.lines().getFirst().skuCode()).isEqualTo("PAY-SKU-1");
        assertThat(payload.lines().getFirst().unitGross()).isEqualByComparingTo(snapshotUnit);
        assertThat(payload.lines().getFirst().unitGross()).isNotEqualByComparingTo("999.00");
        assertThat(payload.lines().getFirst().productName()).isEqualTo("Pay Product");
        assertThat(payload.shippingAddress().toString()).contains("İzmir");

        assertThat(worker.runOnce()).isZero();
        assertThat(fakeErp().exportCalls()).isEqualTo(1);
        assertThat(fakeErp().documentCount()).isEqualTo(1);
    }

    @Test
    void transientFailureBacksOffThenSucceedsWithoutDuplicates() throws Exception {
        Fixture f = payOrder("exp-transient@example.test");
        fakeErp().script(Step.TRANSIENT_FAILURE);

        assertThat(worker.runOnce()).isZero();
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs");
        assertThat(job.get("status")).isEqualTo("FAILED");
        assertThat(job.get("attempts")).isEqualTo(1);
        assertThat((String) job.get("last_error")).contains("Sahte ERP");
        assertThat(jdbc.queryForObject(
            "select next_attempt_at > now() + interval '20 seconds' from order_export_jobs", Boolean.class)).isTrue();

        // Not due yet: nothing is sent.
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeErp().exportCalls()).isEqualTo(1);

        // Backoff doubles: the second failure waits at least ~60 s.
        makeDue();
        fakeErp().script(Step.TRANSIENT_FAILURE);
        assertThat(worker.runOnce()).isZero();
        assertThat(jdbc.queryForObject(
            "select next_attempt_at > now() + interval '50 seconds' from order_export_jobs", Boolean.class)).isTrue();

        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from order_export_jobs", String.class)).isEqualTo("EXPORTED");
        assertThat(fakeErp().documentCount()).isEqualTo(1);
        assertThat(fakeErp().documentFor("b2c:" + f.orderKey())).isPresent();
    }

    @Test
    void timeoutThenAlreadyExistsIsRecoveredByStatusQueryWithoutSecondDocument() throws Exception {
        Fixture f = payOrder("exp-timeout@example.test");
        fakeErp().script(Step.TIMEOUT_STORED);

        assertThat(worker.runOnce()).isEqualTo(1);
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs");
        assertThat(job.get("status")).isEqualTo("EXPORTED");
        assertThat(job.get("erp_document_ref")).isEqualTo("FAKE-DOC-b2c:" + f.orderKey());
        assertThat(fakeErp().exportCalls()).isEqualTo(1);
        assertThat(fakeErp().queryCalls()).isEqualTo(1);
        assertThat(fakeErp().documentCount()).isEqualTo(1);
    }

    @Test
    void timeoutWithUnreachableStatusQueryStaysUnknownAndQueriesBeforeResending() throws Exception {
        Fixture f = payOrder("exp-unknown@example.test");
        fakeErp().script(Step.TIMEOUT_STORED).failNextQueries(1);

        worker.runOnce();
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs");
        assertThat(job.get("status")).isEqualTo("FAILED");
        assertThat(job.get("outcome_unknown")).isEqualTo(true);
        assertThat(fakeErp().documentCount()).isEqualTo(1);

        makeDue();
        worker.runOnce();
        assertThat(jdbc.queryForObject("select status from order_export_jobs", String.class)).isEqualTo("EXPORTED");
        assertThat(jdbc.queryForObject("select outcome_unknown from order_export_jobs", Boolean.class)).isFalse();
        // The second attempt found the document by key; it never exported again.
        assertThat(fakeErp().exportCalls()).isEqualTo(1);
        assertThat(fakeErp().documentCount()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select erp_document_ref from order_export_jobs", String.class))
            .isEqualTo("FAKE-DOC-b2c:" + f.orderKey());
    }

    @Test
    void timeoutWhereErpHasNothingIsRetriedSafely() throws Exception {
        payOrder("exp-timeout-empty@example.test");
        fakeErp().script(Step.TIMEOUT_NOT_STORED);
        worker.runOnce();
        assertThat(jdbc.queryForObject("select status from order_export_jobs", String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select outcome_unknown from order_export_jobs", Boolean.class)).isFalse();
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeErp().documentCount()).isEqualTo(1);
    }

    @Test
    void crashedWorkerLeaseIsRecoveredByQueryingTheErpFirst() throws Exception {
        Fixture f = payOrder("exp-crash@example.test");
        // Simulate: a worker sent the order (document exists) and died without acknowledging.
        fakeErp().script(Step.SUCCESS);
        fakeErp().export(new OrderExportGateway.OrderExportPayload(
            "b2c:" + f.orderKey(), f.orderKey(), "TRY", null, null, null, null, null, null, null, null, null,
            null, null, null, List.of()));
        jdbc.update("""
            update order_export_jobs set status = 'IN_PROGRESS', attempts = 1, locked_by = 'dead-worker',
                locked_at = now() - interval '10 minutes', lease_expires_at = now() - interval '5 minutes'
            """);

        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from order_export_jobs", String.class)).isEqualTo("EXPORTED");
        assertThat(fakeErp().exportCalls()).isEqualTo(1);
        assertThat(fakeErp().documentCount()).isEqualTo(1);

        // A live (unexpired) lease is never stolen.
        Fixture other = payOrder("exp-lease@example.test");
        jdbc.update("""
            update order_export_jobs set status = 'IN_PROGRESS', attempts = 1, locked_by = 'live-worker',
                locked_at = now(), lease_expires_at = now() + interval '5 minutes'
            where external_key = ?
            """, "b2c:" + other.orderKey());
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeErp().exportCalls()).isEqualTo(1);
    }

    @Test
    void exhaustedAttemptsAndPermanentRejectionBecomeDeadAndStayVisible() throws Exception {
        payOrder("exp-dead@example.test");
        fakeErp().script(Step.TRANSIENT_FAILURE, Step.TRANSIENT_FAILURE, Step.TRANSIENT_FAILURE);
        for (int i = 0; i < 3; i++) {
            worker.runOnce();
            makeDue();
        }
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs");
        assertThat(job.get("status")).isEqualTo("DEAD");
        assertThat(job.get("attempts")).isEqualTo(3);
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeErp().exportCalls()).isEqualTo(3);

        jdbc.update("delete from order_export_jobs");
        Fixture second = payOrder("exp-perm@example.test");
        jdbc.update("update order_export_jobs set status = 'PENDING', attempts = 0 where external_key = ?",
            "b2c:" + second.orderKey());
        fakeErp().script(Step.PERMANENT_REJECTION);
        worker.runOnce();
        assertThat(jdbc.queryForObject("select status from order_export_jobs where external_key = ?", String.class,
            "b2c:" + second.orderKey())).isEqualTo("DEAD");
        assertThat(jdbc.queryForObject("select attempts from order_export_jobs where external_key = ?", Integer.class,
            "b2c:" + second.orderKey())).isEqualTo(1);
    }

    @Test
    void disabledGatewayKeepsJobsPendingWithoutBurningAttempts() throws Exception {
        Fixture f = payOrder("exp-disabled@example.test");
        OrderExportWorker disabled = new OrderExportWorker(exportProperties, new DisabledOrderExportGateway(), exportService);
        for (int i = 0; i < 5; i++) assertThat(disabled.runOnce()).isZero();
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs");
        assertThat(job.get("status")).isEqualTo("PENDING");
        assertThat(job.get("attempts")).isEqualTo(0);
        assertThat((String) job.get("last_error")).contains("ERP bağlantısı yapılandırılmadı");
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAID");
        assertThat(fakeErp().exportCalls()).isZero();
    }

    // ---- admin -----------------------------------------------------------

    @Test
    void adminListRetryAndManualAreRoleCheckedIdempotentAndAudited() throws Exception {
        Fixture f = payOrder("exp-admin@example.test");
        Fixture other = payOrder("exp-admin-2@example.test");
        Fixture unpaid = fixture("exp-admin-unpaid@example.test");
        jdbc.update("update order_export_jobs set status = 'DEAD', attempts = 3, last_error = 'ERP hatası' where external_key = ?",
            "b2c:" + f.orderKey());

        seedStaff("admin-exp@example.test", "AdminExpPass-123", "ADMIN");
        seedStaff("manager-exp@example.test", "ManagerExpPass-123", "MANAGEMENT");
        seedStaff("support-exp@example.test", "SupportExpPass-123", "SUPPORT");
        seedStaff("content-exp@example.test", "ContentExpPass-123", "CONTENT");
        Cookie admin = staffLogin("admin-exp@example.test", "AdminExpPass-123");
        Cookie manager = staffLogin("manager-exp@example.test", "ManagerExpPass-123");
        Cookie support = staffLogin("support-exp@example.test", "SupportExpPass-123");
        Cookie content = staffLogin("content-exp@example.test", "ContentExpPass-123");

        String base = "/api/v1/admin/order-exports";
        mvc.perform(get(base)).andExpect(status().isUnauthorized());
        mvc.perform(get(base).cookie(content)).andExpect(status().isForbidden());
        mvc.perform(get(base).cookie(sessionCookie(f.session()))).andExpect(status().isUnauthorized());
        for (Cookie reader : List.of(admin, manager, support)) {
            JsonNode list = readJson(mvc.perform(get(base).cookie(reader)).andExpect(status().isOk()).andReturn());
            assertThat(list.path("items")).hasSize(2);
            assertThat(list.path("counts").path("DEAD").asLong()).isEqualTo(1);
            assertThat(list.path("counts").path("PENDING").asLong()).isEqualTo(1);
            assertThat(list.path("gatewayEnabled").asBoolean()).isTrue();
        }
        JsonNode dead = readJson(mvc.perform(get(base + "?status=DEAD").cookie(support)).andExpect(status().isOk()).andReturn());
        assertThat(dead.path("items")).hasSize(1);
        assertThat(dead.path("items").get(0).path("orderKey").asString()).isEqualTo(f.orderKey());
        mvc.perform(get(base + "?status=BOGUS").cookie(admin)).andExpect(status().isBadRequest());
        JsonNode search = readJson(mvc.perform(get(base + "?q=" + other.orderKey()).cookie(admin)).andReturn());
        assertThat(search.path("items")).hasSize(1);

        JsonNode detail = readJson(mvc.perform(get(base + "/" + f.orderKey()).cookie(support)).andExpect(status().isOk()).andReturn());
        assertThat(detail.path("exists").asBoolean()).isTrue();
        assertThat(detail.path("job").path("externalKey").asString()).isEqualTo("b2c:" + f.orderKey());
        assertThat(detail.path("job").path("lastError").asString()).isEqualTo("ERP hatası");
        assertThat(detail.toString()).doesNotContain("addressLine").doesNotContain("İzmir");
        assertThat(readJson(mvc.perform(get(base + "/" + unpaid.orderKey()).cookie(admin)).andExpect(status().isOk()).andReturn())
            .path("exists").asBoolean()).isFalse();
        mvc.perform(get(base + "/ord_missing").cookie(admin)).andExpect(status().isNotFound());

        // Writes: SUPPORT read-only, CSRF required, order must have a job.
        mvc.perform(postJson(base + "/" + f.orderKey() + "/retry", support, Map.of())).andExpect(status().isForbidden());
        mvc.perform(postJson(base + "/" + f.orderKey() + "/manual", support,
            Map.of("erpReference", "DOC-1", "note", "elle aktarıldı"))).andExpect(status().isForbidden());
        mvc.perform(post(base + "/" + f.orderKey() + "/retry").cookie(admin)).andExpect(status().isForbidden());
        mvc.perform(postJson(base + "/" + unpaid.orderKey() + "/retry", admin, Map.of())).andExpect(status().isNotFound());

        // Retry: DEAD -> PENDING with a fresh budget; repeating is a no-op without a second audit row.
        JsonNode first = readJson(mvc.perform(postJson(base + "/" + f.orderKey() + "/retry", manager, Map.of()))
            .andExpect(status().isOk()).andReturn());
        assertThat(first.path("changed").asBoolean()).isTrue();
        assertThat(first.path("status").asString()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select attempts from order_export_jobs where external_key = ?", Integer.class,
            "b2c:" + f.orderKey())).isZero();
        JsonNode second = readJson(mvc.perform(postJson(base + "/" + f.orderKey() + "/retry", manager, Map.of()))
            .andExpect(status().isOk()).andReturn());
        assertThat(second.path("changed").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject(
            "select count(*) from staff_audit_events where action = 'order_export.retry'", Long.class)).isEqualTo(1L);

        // Manual: reference and note mandatory.
        mvc.perform(postJson(base + "/" + f.orderKey() + "/manual", admin, Map.of("note", "elle aktarıldı")))
            .andExpect(status().isBadRequest());
        mvc.perform(postJson(base + "/" + f.orderKey() + "/manual", admin, Map.of("erpReference", "DOC-77")))
            .andExpect(status().isBadRequest());
        mvc.perform(postJson(base + "/" + f.orderKey() + "/manual", admin, Map.of("erpReference", "DOC-77", "note", "kısa")))
            .andExpect(status().isBadRequest());
        JsonNode manual = readJson(mvc.perform(postJson(base + "/" + f.orderKey() + "/manual", admin,
            Map.of("erpReference", "DOC-77", "note", "Netsis'e elle girildi, fiş no kayıtta."))).andExpect(status().isOk()).andReturn());
        assertThat(manual.path("changed").asBoolean()).isTrue();
        assertThat(manual.path("status").asString()).isEqualTo("EXPORTED");
        Map<String, Object> job = jdbc.queryForMap("select * from order_export_jobs where external_key = ?", "b2c:" + f.orderKey());
        assertThat(job.get("status")).isEqualTo("EXPORTED");
        assertThat(job.get("export_method")).isEqualTo("MANUAL");
        assertThat(job.get("erp_document_ref")).isEqualTo("DOC-77");
        assertThat(job.get("manual_by_staff_id")).isNotNull();

        // Same reference again is an idempotent replay; another one is refused; retry is a no-op.
        assertThat(readJson(mvc.perform(postJson(base + "/" + f.orderKey() + "/manual", admin,
            Map.of("erpReference", "DOC-77", "note", "tekrar kayıt notu"))).andExpect(status().isOk()).andReturn())
            .path("changed").asBoolean()).isFalse();
        mvc.perform(postJson(base + "/" + f.orderKey() + "/manual", admin,
            Map.of("erpReference", "DOC-88", "note", "farklı referans denemesi"))).andExpect(status().isConflict());
        assertThat(readJson(mvc.perform(postJson(base + "/" + f.orderKey() + "/retry", admin, Map.of()))
            .andExpect(status().isOk()).andReturn()).path("changed").asBoolean()).isFalse();

        assertThat(jdbc.queryForList(
            "select action from staff_audit_events where target_type = 'ORDER_EXPORT' order by id", String.class))
            .containsExactly("order_export.retry", "order_export.manual");
        assertThat(jdbc.queryForObject(
            "select metadata->>'erpReference' from staff_audit_events where action = 'order_export.manual'", String.class))
            .isEqualTo("DOC-77");

        // The manually exported order is never sent again by the worker; the other one is.
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeErp().documentFor("b2c:" + f.orderKey())).isEmpty();
        assertThat(fakeErp().documentFor("b2c:" + other.orderKey())).isPresent();
    }

    // ---- customer --------------------------------------------------------

    @Test
    void customerOrderDetailShowsNeutralStatusAndHidesErpInternals() throws Exception {
        Fixture unpaid = fixture("exp-cust-unpaid@example.test");
        JsonNode before = customerOrder(unpaid);
        assertThat(before.path("processing").isNull() || before.path("processing").isMissingNode()).isTrue();

        Fixture f = payOrder("exp-cust@example.test");
        jdbc.update("update order_export_jobs set last_error = 'ERP bağlantısı yapılandırılmadı', status = 'FAILED', attempts = 2");
        String pending = mvc.perform(get("/api/v1/account/orders/" + f.orderKey()).cookie(sessionCookie(f.session())))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(pending).path("processing").path("state").asString()).isEqualTo("RECEIVED");
        assertThat(json.readTree(pending).path("processing").path("message").asString()).contains("işleme alınması bekleniyor");

        jdbc.update("update order_export_jobs set status = 'PENDING', next_attempt_at = now()");
        worker.runOnce();
        String done = mvc.perform(get("/api/v1/account/orders/" + f.orderKey()).cookie(sessionCookie(f.session())))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(done).path("processing").path("state").asString()).isEqualTo("PROCESSING");
        assertThat(json.readTree(done).path("processing").path("message").asString()).isEqualTo("Siparişiniz işleme alındı.");
        for (String body : List.of(pending, done)) {
            assertThat(body).doesNotContain("FAKE-DOC").doesNotContain("b2c:").doesNotContain("ERP bağlantısı")
                .doesNotContain("externalKey").doesNotContain("erpDocumentRef").doesNotContain("lastError");
        }
    }

    // ---- 6. tur: sale unit / package quantity snapshot on the order line (V42) ----------------

    @Test
    void orderLineSnapshotsSaleUnitAndPackageQuantityImmutablyAndExposesItEverywhere() throws Exception {
        jdbc.update("update catalog_skus set sale_unit = 'KUTU', package_quantity = 12 where sku_code = 'PAY-SKU-1'");
        Fixture f = payOrder("exp-unit@example.test");

        Map<String, Object> line = jdbc.queryForMap("select sale_unit, package_quantity from commerce_order_lines");
        assertThat(line.get("sale_unit")).isEqualTo("KUTU");
        assertThat((BigDecimal) line.get("package_quantity")).isEqualByComparingTo("12");

        // The SKU is edited afterwards: the order keeps what the customer bought.
        jdbc.update("update catalog_skus set sale_unit = 'ADET', package_quantity = 1 where sku_code = 'PAY-SKU-1'");
        assertThat(jdbc.queryForObject("select sale_unit from commerce_order_lines", String.class)).isEqualTo("KUTU");
        // ... and nothing, not even a direct write, can change the snapshot.
        assertThatThrownBy(() -> jdbc.update("update commerce_order_lines set sale_unit = 'ADET', package_quantity = 1"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update commerce_order_lines set sale_unit = null, package_quantity = null"))
            .isInstanceOf(DataIntegrityViolationException.class);
        // Unrelated line updates are unaffected by the immutability trigger.
        jdbc.update("update commerce_order_lines set created_at = created_at");
        // The closed set and the "only packages may hold more than one" rule hold for the snapshot too.
        assertThatThrownBy(() -> jdbc.update("""
            insert into commerce_order_lines(order_id, line_no, sku_id, sku_code, product_slug, product_name, quantity,
                unit_gross, vat_rate, original_gross, discount, net, vat, gross, sale_unit, package_quantity)
            select order_id, 2, sku_id, sku_code, product_slug, product_name, quantity,
                unit_gross, vat_rate, original_gross, discount, net, vat, gross, 'ADET', 6 from commerce_order_lines
            """)).isInstanceOf(DataIntegrityViolationException.class);

        // Customer order detail (also the admin order detail, which serves the same view).
        JsonNode detail = customerOrder(f).path("lines").get(0);
        assertThat(detail.path("saleUnit").asString()).isEqualTo("KUTU");
        assertThat(detail.path("packageQuantity").decimalValue()).isEqualByComparingTo("12");

        // ERP export payload carries the snapshot, not the (now ADET) live SKU.
        assertThat(worker.runOnce()).isEqualTo(1);
        var payloadLine = fakeErp().lastPayload().lines().getFirst();
        assertThat(payloadLine.saleUnit()).isEqualTo("KUTU");
        assertThat(payloadLine.packageQuantity()).isEqualByComparingTo("12");
        // Existing semantics untouched.
        assertThat(payloadLine.quantity()).isEqualByComparingTo(jdbc.queryForObject("select quantity from commerce_order_lines", BigDecimal.class));
    }

    @Test
    void orderLineWithoutRecordedUnitStaysNullAndIsReportedAsUnknown() throws Exception {
        Fixture f = payOrder("exp-unit-legacy@example.test");
        // Simulate an order created before V42: the column was never filled. Triggers are paused for this fixture only.
        jdbc.execute("alter table commerce_order_lines disable trigger commerce_order_line_unit_immutable");
        try {
            jdbc.update("update commerce_order_lines set sale_unit = null, package_quantity = null");
        } finally {
            jdbc.execute("alter table commerce_order_lines enable trigger commerce_order_line_unit_immutable");
        }
        JsonNode line = customerOrder(f).path("lines").get(0);
        assertThat(line.path("saleUnit").isNull() || line.path("saleUnit").isMissingNode()).isTrue();
        assertThat(line.path("packageQuantity").isNull() || line.path("packageQuantity").isMissingNode()).isTrue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeErp().lastPayload().lines().getFirst().saleUnit()).isNull();
    }

    private JsonNode customerOrder(Fixture f) throws Exception {
        return readJson(mvc.perform(get("/api/v1/account/orders/" + f.orderKey()).cookie(sessionCookie(f.session())))
            .andExpect(status().isOk()).andReturn());
    }

    // ---- helpers ---------------------------------------------------------

    private FakeOrderExportGateway fakeErp() {
        return (FakeOrderExportGateway) exportGateway;
    }

    private void makeDue() {
        jdbc.update("update order_export_jobs set next_attempt_at = now() - interval '1 second' where status in ('PENDING', 'FAILED')");
    }

    private Fixture payOrder(String email) throws Exception {
        Fixture f = fixture(email);
        startAndKey(f);
        byte[] body = eventBody(f, "evt-" + UUID.randomUUID(), "SUCCEEDED", f.amount().toPlainString(), "TRY");
        mvc.perform(webhook(body, fake().sign(body, now()))).andExpect(status().isOk());
        assertThat(orderStatus(f.orderKey())).isEqualTo("PAID");
        return f;
    }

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
