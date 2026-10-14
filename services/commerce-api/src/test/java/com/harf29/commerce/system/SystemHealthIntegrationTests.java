package com.harf29.commerce.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.util.Map;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class SystemHealthIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String CSRF = "system-health-csrf-token";
    static final String ADMIN = "sys-root@example.test";
    static final String ADMIN_PASSWORD = "SysRootStrongPass-123";
    static final String METRICS_TOKEN = "metrics-token-for-tests-0123456789";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> ADMIN);
        registry.add("staff.bootstrap-password", () -> ADMIN_PASSWORD);
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_syshealth");
        registry.add("notification.worker-enabled", () -> "false");
        registry.add("commerce.metrics.token", () -> METRICS_TOKEN);
        registry.add("system-health.cache-seconds", () -> "1");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;

    @BeforeEach
    void reset() {
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from staff_account_roles where staff_account_id in (select id from staff_accounts where normalized_email <> ?)", ADMIN);
        jdbc.update("delete from staff_accounts where normalized_email <> ?", ADMIN);
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from durable_jobs");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from notification_outbox");
        jdbc.update("delete from stock_alert_events");
        jdbc.update("delete from payment_reconciliation_jobs");
        jdbc.update("delete from payment_attempts");
        jdbc.update("delete from inventory_reservations");
        jdbc.update("delete from commerce_order_events");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from catalog_sync_runs");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_products");
    }

    @Test
    void emptySystemIsOk() throws Exception {
        JsonNode report = report(login(ADMIN, ADMIN_PASSWORD));
        assertThat(report.path("overall").asText()).isEqualTo("ok");
        assertThat(report.path("checks")).hasSize(14);
        report.path("checks").forEach(check -> assertThat(check.path("status").asText()).as(check.path("key").asText()).isEqualTo("ok"));
        assertThat(report.path("deadItems")).isEmpty();
    }

    @Test
    void thresholdsMapBacklogAgeAndDeadCountsToStatuses() throws Exception {
        Cookie admin = login(ADMIN, ADMIN_PASSWORD);

        // Durable jobs: one DEAD row -> warning (default dead-warning 1, critical 10).
        insertJob("DEAD", "now()", "k-dead");
        assertThat(check(report(admin), "durable_jobs").path("status").asText()).isEqualTo("warning");
        assertThat(check(report(admin), "durable_jobs").path("metrics").path("dead").asLong()).isEqualTo(1);

        // A READY job that has been due for an hour -> critical (age-critical 1800 s).
        insertJob("READY", "now() - interval '1 hour'", "k-old");
        JsonNode jobs = check(report(admin), "durable_jobs");
        assertThat(jobs.path("status").asText()).isEqualTo("critical");
        assertThat(jobs.path("metrics").path("ready").asLong()).isEqualTo(1);
        assertThat(jobs.path("metrics").path("oldest").asLong()).isGreaterThanOrEqualTo(3500);

        // A READY job 10 minutes late -> warning only (age-warning 300 s, critical 1800 s).
        jdbc.update("delete from durable_jobs");
        insertJob("READY", "now() - interval '10 minutes'", "k-late");
        assertThat(check(report(admin), "durable_jobs").path("status").asText()).isEqualTo("warning");

        // Notifications: RETRY/PENDING backlog and DEAD.
        insertNotification("PENDING", "n-1"); insertNotification("RETRY", "n-2"); insertNotification("DEAD", "n-3");
        JsonNode notifications = check(report(admin), "notification_outbox");
        assertThat(notifications.path("metrics").path("pending").asLong()).isEqualTo(1);
        assertThat(notifications.path("metrics").path("retry").asLong()).isEqualTo(1);
        assertThat(notifications.path("metrics").path("dead").asLong()).isEqualTo(1);
        assertThat(notifications.path("status").asText()).isEqualTo("warning");

        // Payment reconciliation: any DEAD job is critical (money).
        assertThat(check(report(admin), "payment_reconciliation").path("status").asText()).isEqualTo("ok");
        long order = order("AWAITING_PAYMENT", "now() + interval '10 minutes'", "ord-pay");
        long attempt = jdbc.queryForObject("""
            insert into payment_attempts(attempt_key, order_id, attempt_no, provider, status, amount, currency)
            values ('att-1', ?, 1, 'test', 'PENDING_PROVIDER', 10, 'TRY') returning id
            """, Long.class, order);
        jdbc.update("insert into payment_reconciliation_jobs(order_id, payment_attempt_id, reason, status) values (?, ?, 'TEST', 'DEAD')", order, attempt);
        JsonNode payments = check(report(admin), "payment_reconciliation");
        assertThat(payments.path("status").asText()).isEqualTo("critical");
        assertThat(payments.path("metrics").path("dead").asLong()).isEqualTo(1);

        // Reservation expiry: overdue AWAITING_PAYMENT beyond the grace period.
        order("AWAITING_PAYMENT", "now() - interval '1 hour'", "ord-overdue");
        JsonNode reservations = check(report(admin), "reservation_expiry");
        assertThat(reservations.path("metrics").path("overdue").asLong()).isEqualTo(1);
        assertThat(reservations.path("status").asText()).isEqualTo("critical");

        // Catalog sync: failures in the last 24 hours.
        jdbc.update("insert into catalog_sync_runs(source, mode, status, finished_at) values ('test', 'FULL', 'FAILED', now())");
        assertThat(check(report(admin), "catalog_sync").path("metrics").path("failed24h").asLong()).isEqualTo(1);

        assertThat(report(admin).path("overall").asText()).isEqualTo("critical");
    }

    @Test
    void unknownDeliveryNotificationsAreReportedAndResolvedManuallyWithAudit() throws Exception {
        Cookie admin = login(ADMIN, ADMIN_PASSWORD);
        insertNotification("UNKNOWN_DELIVERY", "n-unknown-1");
        insertNotification("UNKNOWN_DELIVERY", "n-unknown-2");
        JsonNode notifications = check(report(admin), "notification_outbox");
        assertThat(notifications.path("metrics").path("unknown").asLong()).isEqualTo(2);
        assertThat(notifications.path("status").asText()).isEqualTo("warning");
        assertThat(notifications.path("message").asText()).contains("teslimatı belirsiz");
        assertThat(notifications.path("href").asText()).isEqualTo("/bildirimler");
        // The queue list exposes the state so /bildirimler can offer the decision.
        assertThat(mvc.perform(get("/api/v1/admin/notifications").cookie(admin)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).contains("UNKNOWN_DELIVERY");

        long resend = jdbc.queryForObject("select id from notification_outbox where event_key = 'n-unknown-1'", Long.class);
        long markSent = jdbc.queryForObject("select id from notification_outbox where event_key = 'n-unknown-2'", Long.class);
        resolve(admin, resend, "BOGUS").andExpect(status().isBadRequest());
        resolve(admin, resend, "RESEND").andExpect(status().isOk());
        resolve(admin, markSent, "MARK_SENT").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select status from notification_outbox where id = ?", String.class, resend)).isEqualTo("RETRY");
        assertThat(jdbc.queryForObject("select status from notification_outbox where id = ?", String.class, markSent)).isEqualTo("SENT");
        // A decision is only possible for rows that are actually UNKNOWN_DELIVERY.
        resolve(admin, markSent, "RESEND").andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject(
            "select count(*) from staff_audit_events where action in ('NOTIFICATION_UNKNOWN_RESEND','NOTIFICATION_UNKNOWN_MARK_SENT')",
            Long.class)).isEqualTo(2L);
        // The generic retry endpoint must not bypass the decision for unknown rows.
        insertNotification("UNKNOWN_DELIVERY", "n-unknown-3");
        long third = jdbc.queryForObject("select id from notification_outbox where event_key = 'n-unknown-3'", Long.class);
        mvc.perform(post("/api/v1/admin/notifications/" + third + "/retry").cookie(admin, new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isNotFound());
    }

    private org.springframework.test.web.servlet.ResultActions resolve(Cookie admin, long id, String decision) throws Exception {
        return mvc.perform(post("/api/v1/admin/notifications/" + id + "/resolve-unknown")
            .cookie(admin, new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF)).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"decision\":\"" + decision + "\"}"));
    }

    @Test
    void staticThresholdHelpersAreOrdered() {
        assertThat(SystemHealthService.byCount(0, 1, 10)).isEqualTo(SystemHealthService.Level.ok);
        assertThat(SystemHealthService.byCount(1, 1, 10)).isEqualTo(SystemHealthService.Level.warning);
        assertThat(SystemHealthService.byCount(10, 1, 10)).isEqualTo(SystemHealthService.Level.critical);
        assertThat(SystemHealthService.worst(SystemHealthService.Level.ok, SystemHealthService.Level.critical, SystemHealthService.Level.warning))
            .isEqualTo(SystemHealthService.Level.critical);
    }

    @Test
    void onlyAdminAndManagementMayReadAndOnlyAdminMayRequeue() throws Exception {
        seed("sys-mgmt@example.test", "MANAGEMENT");
        seed("sys-support@example.test", "SUPPORT");
        seed("sys-content@example.test", "CONTENT");
        long job = insertJob("DEAD", "now()", "k-role");

        mvc.perform(get("/api/v1/admin/system-health")).andExpect(status().isUnauthorized());
        for (String denied : new String[] {"sys-support@example.test", "sys-content@example.test"}) {
            Cookie c = login(denied, "SysStaffPass-12345");
            mvc.perform(get("/api/v1/admin/system-health").cookie(c)).andExpect(status().isForbidden());
            mvc.perform(postJson("/api/v1/admin/system-health/durable-jobs/" + job + "/requeue", c)).andExpect(status().isForbidden());
        }
        Cookie mgmt = login("sys-mgmt@example.test", "SysStaffPass-12345");
        mvc.perform(get("/api/v1/admin/system-health").cookie(mgmt)).andExpect(status().isOk());
        mvc.perform(postJson("/api/v1/admin/system-health/durable-jobs/" + job + "/requeue", mgmt)).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select status from durable_jobs where id = ?", String.class, job)).isEqualTo("DEAD");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action like 'system.%'", Long.class)).isZero();
    }

    @Test
    void requeueMovesDeadRowsBackAuditsOnceAndIsIdempotent() throws Exception {
        Cookie admin = login(ADMIN, ADMIN_PASSWORD);

        long job = insertJob("DEAD", "now()", "k-requeue");
        JsonNode first = requeue(admin, "durable-jobs", job, 200);
        assertThat(first.path("requeued").asBoolean()).isTrue();
        Map<String, Object> row = jdbc.queryForMap("select status, attempts, last_error from durable_jobs where id = ?", job);
        assertThat(row.get("status")).isEqualTo("READY");
        assertThat(((Number) row.get("attempts")).intValue()).isZero();
        assertThat(row.get("last_error")).isNull();
        JsonNode second = requeue(admin, "durable-jobs", job, 200);
        assertThat(second.path("requeued").asBoolean()).isFalse();
        assertThat(second.path("status").asText()).isEqualTo("READY");

        long product = product();
        long outbox = jdbc.queryForObject("insert into search_index_outbox(product_id, status, attempts, last_error, finished_at) values (?, 'DEAD', 8, 'boom', now()) returning id", Long.class, product);
        assertThat(requeue(admin, "search-outbox", outbox, 200).path("requeued").asBoolean()).isTrue();
        assertThat(requeue(admin, "search-outbox", outbox, 200).path("requeued").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("select status from search_index_outbox where id = ?", String.class, outbox)).isEqualTo("READY");

        long sku = jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, 'ERP-SYS-SKU', 'SYS-SKU', 'default', 'AD', 'TRY', 20, 10, 5, true, 1) returning id
            """, Long.class, product);
        long event = jdbc.queryForObject("""
            insert into stock_alert_events(sku_id, attempts, last_error, processed_at, outcome) values (?, 8, 'boom', now(), 'DEAD') returning id
            """, Long.class, sku);
        assertThat(requeue(admin, "stock-alert-events", event, 200).path("requeued").asBoolean()).isTrue();
        assertThat(requeue(admin, "stock-alert-events", event, 200).path("requeued").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("select processed_at is null and outcome is null from stock_alert_events where id = ?", Boolean.class, event)).isTrue();

        // Exactly one audit event per real transition, with the acting staff id and no payload data.
        assertThat(jdbc.queryForList("select action from staff_audit_events where action like 'system.%' order by id", String.class))
            .containsExactly("system.durable_job.requeue", "system.search_outbox.requeue", "system.stock_alert_event.requeue");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action like 'system.%' and staff_account_id is not null", Long.class)).isEqualTo(3);

        // Unknown id / kind.
        requeue(admin, "durable-jobs", 9_999_999L, 404);
        requeue(admin, "nonsense", 1L, 404);

        // A READY job is left untouched and not audited.
        long ready = insertJob("READY", "now()", "k-ready");
        assertThat(requeue(admin, "durable-jobs", ready, 200).path("requeued").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action like 'system.%'", Long.class)).isEqualTo(3);
    }

    @Test
    void requeueRefusesWhenAnActiveRowForTheSameWorkAlreadyExists() throws Exception {
        Cookie admin = login(ADMIN, ADMIN_PASSWORD);
        long dead = insertJob("DEAD", "now()", "k-same");
        insertJob("READY", "now()", "k-same");
        requeue(admin, "durable-jobs", dead, 409);
        assertThat(jdbc.queryForObject("select status from durable_jobs where id = ?", String.class, dead)).isEqualTo("DEAD");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action like 'system.%'", Long.class)).isZero();
    }

    @Test
    void requestIdIsGeneratedValidatedAndEchoed() throws Exception {
        String generated = mvc.perform(get("/api/v1/system/info")).andExpect(status().isOk())
            .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(generated).matches("^[0-9a-f-]{36}$");

        String kept = mvc.perform(get("/api/v1/system/info").header("X-Request-Id", "req-abc-12345.xyz"))
            .andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(kept).isEqualTo("req-abc-12345.xyz");

        for (String bad : new String[] {"short", "x".repeat(65), "has space and \"quotes\"", "line\\nbreak-injection"}) {
            String replaced = mvc.perform(get("/api/v1/system/info").header("X-Request-Id", bad))
                .andReturn().getResponse().getHeader("X-Request-Id");
            assertThat(replaced).isNotEqualTo(bad).matches("^[0-9a-f-]{36}$");
        }
    }

    @Test
    void prometheusRequiresTheBearerTokenAndExposesBoundedBacklogGauges() throws Exception {
        mvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer wrong-token-0123456789")).andExpect(status().isUnauthorized());
        // Staff sessions do not substitute for the scrape token.
        mvc.perform(get("/actuator/prometheus").cookie(login(ADMIN, ADMIN_PASSWORD))).andExpect(status().isUnauthorized());

        insertJob("DEAD", "now()", "k-metrics");
        Thread.sleep(1_100); // system-health.cache-seconds=1
        String body = mvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + METRICS_TOKEN))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("commerce_system_backlog{check=\"durable_jobs\",metric=\"dead\"} 1.0");
        assertThat(body).contains("commerce_system_health_status{check=\"payment_reconciliation\"}");
        assertThat(body).doesNotContain("@example.test");

        // Every catalogued gauge is backed by a real check metric (a typo in the catalogue would stay NaN).
        SystemHealthMetrics.CATALOGUE.forEach((check, metrics) -> metrics.forEach(metric ->
            assertThat(body).as(check + "/" + metric)
                .containsPattern("commerce_system_backlog\\{check=\"" + check + "\",metric=\"" + metric + "\"\\} (?!NaN)\\S+")));

        // Health probes stay open for the platform.
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void orderExportBacklogAndDeadAreReportedAndCappedWithoutErpConnection() throws Exception {
        Cookie admin = login(ADMIN, ADMIN_PASSWORD);
        assertThat(check(report(admin), "order_export").path("status").asText()).isEqualTo("ok");

        long late = order("PAID", "now() + interval '10 minutes'", "ord-exp-late");
        long dead = order("PAID", "now() + interval '10 minutes'", "ord-exp-dead");
        jdbc.update("insert into order_export_jobs(order_id, external_key, status, next_attempt_at) values (?, 'b2c:ord-exp-late', 'FAILED', now() - interval '2 hours')", late);
        JsonNode backlog = check(report(admin), "order_export");
        // Two hours late would be critical, but the default (disabled) ERP gateway caps it at warning.
        assertThat(backlog.path("status").asText()).isEqualTo("warning");
        assertThat(backlog.path("metrics").path("pending").asLong()).isEqualTo(1);
        assertThat(backlog.path("metrics").path("oldest").asLong()).isGreaterThanOrEqualTo(7000);
        assertThat(backlog.path("message").asText()).contains("ERP bağlantısı yapılandırılmadı");
        assertThat(backlog.path("href").asText()).isEqualTo("/erp-aktarim");

        jdbc.update("insert into order_export_jobs(order_id, external_key, status, attempts, last_error) values (?, 'b2c:ord-exp-dead', 'DEAD', 10, 'x')", dead);
        JsonNode withDead = check(report(admin), "order_export");
        assertThat(withDead.path("metrics").path("dead").asLong()).isEqualTo(1);
        assertThat(withDead.path("status").asText()).isEqualTo("warning");
    }

    // ---- fixtures --------------------------------------------------------

    private long insertJob(String status, String availableAt, String businessKey) {
        String locked = "RUNNING".equals(status) ? ", now(), 'w'" : ", null, null";
        return jdbc.queryForObject("insert into durable_jobs(job_type, business_key, status, attempts, max_attempts, available_at, locked_at, locked_by, last_error)"
            + " values ('TEST_JOB', ?, ?, 3, 5, " + availableAt + locked + ", 'error') returning id", Long.class, businessKey, status);
    }

    private void insertNotification(String status, String key) {
        jdbc.update("insert into notification_outbox(event_key, recipient_email, template_key, payload, status, available_at) values (?, 'person@example.test', 'T', '{}'::jsonb, ?, now() - interval '1 minute')", key, status);
    }

    private long product() {
        return jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, source_revision) values ('ERP-SYS-P', 'sys-p', 'Sys P', 1) returning id
            """, Long.class);
    }

    private long order(String status, String reservationExpiresAt, String key) {
        Long account = jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash) values (?, ?, 'x') returning id
            """, Long.class, key + "@example.test", key + "@example.test");
        Long cart = jdbc.queryForObject("insert into commerce_carts(customer_account_id) values (?) returning id", Long.class, account);
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, expires_at) values (?, ?, now() + interval '1 day') returning id
            """, Long.class, account, cart);
        return jdbc.queryForObject("insert into commerce_orders(order_key, account_id, checkout_draft_id, idempotency_key, status, currency,"
            + " merchandise_gross, discount, shipping_gross, net_total, vat_total, grand_total, shipping_method, shipping_address_snapshot,"
            + " billing_address_snapshot, terms_version, terms_accepted_at, quote_fingerprint, reservation_expires_at)"
            + " values (?, ?, ?, ?, ?, 'TRY', 10, 0, 0, 8, 2, 10, 'STANDARD', '{}'::jsonb, '{}'::jsonb, 'v1', now(), repeat('a',64), " + reservationExpiresAt + ") returning id",
            Long.class, key, account, draft, key, status);
    }

    private JsonNode requeue(Cookie who, String kind, long id, int expected) throws Exception {
        String body = mvc.perform(postJson("/api/v1/admin/system-health/" + kind + "/" + id + "/requeue", who))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return body.isBlank() ? json.createObjectNode() : json.readTree(body);
    }

    private JsonNode report(Cookie who) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/admin/system-health").cookie(who))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private static JsonNode check(JsonNode report, String key) {
        for (JsonNode check : report.path("checks")) if (check.path("key").asText().equals(key)) return check;
        throw new AssertionError("missing check " + key);
    }

    private void seed(String email, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode("SysStaffPass-12345"));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
    }

    private MockHttpServletRequestBuilder postJson(String url, Cookie session) {
        return post(url).cookie(session, new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content("{}");
    }

    private Cookie login(String email, String password) throws Exception {
        String setCookie = mvc.perform(post("/api/v1/admin/auth/login")
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF)).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn().getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }
}
