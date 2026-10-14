package com.harf29.commerce.anomaly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.catalog.admin.AdminCatalogService;
import com.harf29.commerce.catalog.admin.AdminVariantService;
import com.harf29.commerce.staff.StaffService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CatalogAnomalyAdminIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("staff.bootstrap-email", () -> "anomaly-admin@example.test");
        r.add("staff.bootstrap-password", () -> "AnomalyAdmin-Test-1234");
        r.add("staff.session-cookie-name", () -> "29harf_staff");
        r.add("staff.cookie-secure", () -> "false");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StaffService staffService;
    @Autowired AdminCatalogService catalog;
    @Autowired AdminVariantService variants;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    private static final String CSRF = "anomaly-csrf-token-1234567890";
    private static final String BASE = "/api/v1/admin/analytics/catalog-anomalies";
    private long adminId;

    @BeforeEach
    void reset() {
        jdbc.update("delete from catalog_anomalies");
        jdbc.update("delete from staff_audit_events where action = 'CATALOG_ANOMALY_REVIEWED'");
        adminId = jdbc.queryForObject("select id from staff_accounts where normalized_email = 'anomaly-admin@example.test'", Long.class);
    }

    // ---- detection on admin edits ----------------------------------------

    @Test
    void variantEditsRecordPriceStockAndDeactivationAnomalies() {
        long product = adminProduct("500", "100.00");
        long sku = skuOf(product);

        // unchanged edit: no anomaly
        var current = variants.detail(product, sku);
        variants.update(adminId, product, sku, edit(current, "100.00", "500", true));
        assertThat(rows()).isEmpty();

        current = variants.detail(product, sku);
        variants.update(adminId, product, sku, edit(current, "20.00", "0", true)); // -80% price, stock wiped
        List<Map<String, Object>> rows = rows();
        assertThat(rows).extracting(r -> r.get("anomaly_type")).containsExactlyInAnyOrder("PRICE_DROP", "STOCK_DROP");
        assertThat(rows).extracting(r -> r.get("source")).containsOnly("ADMIN_EDIT");
        assertThat(rows).extracting(r -> r.get("severity")).containsOnly("CRITICAL");

        jdbc.update("delete from catalog_anomalies");
        current = variants.detail(product, sku);
        variants.update(adminId, product, sku, edit(current, "0.00", "0", true));
        assertThat(rows()).extracting(r -> r.get("anomaly_type")).containsExactly("PRICE_ZERO");

        jdbc.update("delete from catalog_anomalies");
        paidUnfulfilledOrder(sku);
        current = variants.detail(product, sku);
        variants.update(adminId, product, sku, edit(current, "0.00", "0", false));
        assertThat(rows()).extracting(r -> r.get("anomaly_type")).containsExactly("SKU_DEACTIVATED_WITH_OPEN_ORDERS");
    }

    @Test
    void productEditRecordsAnomalyAndRolledBackEditLeavesNone() {
        long product = adminProduct("500", "100.00");
        long sku = skuOf(product);
        catalog.update(adminId, product, new AdminCatalogService.ProductPatch(null, null, null, null, null, null, null,
            new BigDecimal("160.00"), null, null, null, null));
        assertThat(rows()).extracting(r -> r.get("anomaly_type")).containsExactly("PRICE_INCREASE");

        jdbc.update("delete from catalog_anomalies");
        // A stale version makes the edit fail: nothing is changed and nothing is recorded.
        var current = variants.detail(product, sku);
        var stale = new AdminVariantService.Edit(current.version() + 5, current.skuCode(), null, new BigDecimal("1.00"),
            BigDecimal.ZERO, new BigDecimal("20"), true);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> variants.update(adminId, product, sku, stale))
            .isInstanceOf(ResponseStatusException.class);
        assertThat(rows()).isEmpty();
    }

    // ---- API: list, filters, roles ----------------------------------------

    @Test
    void listFiltersPaginationAndValidation() throws Exception {
        long a = insert("STOCK_DROP", "CRITICAL", "-2 days");
        long b = insert("PRICE_DROP", "WARNING", "-1 days");
        insert("STOCK_JUMP", "WARNING", "-1 hours");
        jdbc.update("update catalog_anomalies set reviewed_at = now(), reviewed_by = ? where id = ?", adminId, b);
        Cookie admin = login("anomaly-admin@example.test", "AnomalyAdmin-Test-1234");

        JsonNode all = fetch(admin, "");
        assertThat(all.path("total").asLong()).isEqualTo(3);
        assertThat(all.path("items").get(0).path("type").asText()).isEqualTo("STOCK_JUMP"); // newest first
        assertThat(fetch(admin, "?type=PRICE_DROP").path("total").asLong()).isEqualTo(1);
        assertThat(fetch(admin, "?severity=CRITICAL").path("items").get(0).path("id").asLong()).isEqualTo(a);
        assertThat(fetch(admin, "?reviewed=UNREVIEWED").path("total").asLong()).isEqualTo(2);
        assertThat(fetch(admin, "?reviewed=REVIEWED").path("total").asLong()).isEqualTo(1);
        assertThat(fetch(admin, "?reviewed=REVIEWED").path("items").get(0).path("reviewedBy").asLong()).isEqualTo(adminId);
        assertThat(fetch(admin, "?size=1&page=2").path("items")).hasSize(1);
        // date filter uses Istanbul days: only the anomaly created "-1 hours" is within today
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Europe/Istanbul")).toString();
        long todays = jdbc.queryForObject(
            "select count(*) from catalog_anomalies where (created_at at time zone 'Europe/Istanbul')::date = ?::date", Long.class, today);
        assertThat(fetch(admin, "?from=" + today + "&to=" + today).path("total").asLong()).isEqualTo(todays);
        assertThat(fetch(admin, "?from=2020-01-01&to=2020-01-02").path("total").asLong()).isZero();

        for (String bad : new String[] {"?type=NOPE", "?severity=BAD", "?reviewed=MAYBE", "?size=101", "?size=0", "?page=-1",
            "?from=2026-02-02&to=2026-02-01", "?from=bad"}) {
            mvc.perform(get(BASE + bad).cookie(admin)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void rolesViewReviewAndAudit() throws Exception {
        long id = insert("PRICE_ZERO", "CRITICAL", "-1 hours");
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/summary")).andExpect(status().isUnauthorized());

        createStaff("an-content@example.test", "CONTENT");
        createStaff("an-warehouse@example.test", "WAREHOUSE");
        createStaff("an-mgmt@example.test", "MANAGEMENT");
        createStaff("an-support@example.test", "SUPPORT");
        Cookie content = login("an-content@example.test", "AnomalyRole-Test-1234");
        Cookie warehouse = login("an-warehouse@example.test", "AnomalyRole-Test-1234");
        Cookie mgmt = login("an-mgmt@example.test", "AnomalyRole-Test-1234");
        Cookie support = login("an-support@example.test", "AnomalyRole-Test-1234");

        // SUPPORT has no access at all.
        mvc.perform(get(BASE).cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/summary").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/" + id + "/review").cookie(support, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        // CONTENT may view but not review.
        for (Cookie viewer : new Cookie[] {content, warehouse, mgmt}) {
            mvc.perform(get(BASE).cookie(viewer)).andExpect(status().isOk());
            mvc.perform(get(BASE + "/summary").cookie(viewer)).andExpect(status().isOk());
        }
        mvc.perform(post(BASE + "/" + id + "/review").cookie(content, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        assertThat(isReviewed(id)).isFalse();
        // CSRF is required.
        mvc.perform(post(BASE + "/" + id + "/review").cookie(warehouse).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/999999/review").cookie(warehouse, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/" + id + "/review").cookie(warehouse, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("note", "x".repeat(501)))))
            .andExpect(status().isBadRequest());

        // WAREHOUSE reviews with a note; audited exactly once; a second review changes nothing.
        JsonNode reviewed = json.readTree(mvc.perform(post(BASE + "/" + id + "/review").cookie(warehouse, csrf())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("note", "Netsis fiyatı düzeltildi."))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(reviewed.path("reviewedAt").isNull()).isFalse();
        assertThat(reviewed.path("reviewNote").asText()).isEqualTo("Netsis fiyatı düzeltildi.");
        Long warehouseId = jdbc.queryForObject("select id from staff_accounts where normalized_email = 'an-warehouse@example.test'", Long.class);
        assertThat(reviewed.path("reviewedBy").asLong()).isEqualTo(warehouseId);
        mvc.perform(post(BASE + "/" + id + "/review").cookie(mgmt, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("note", "ikinci")))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select review_note from catalog_anomalies where id = ?", String.class, id))
            .isEqualTo("Netsis fiyatı düzeltildi.");
        assertThat(jdbc.queryForObject("""
            select count(*) from staff_audit_events
            where action = 'CATALOG_ANOMALY_REVIEWED' and target_type = 'CATALOG_ANOMALY' and target_key = ?
            """, Long.class, Long.toString(id))).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select staff_account_id from staff_audit_events where action = 'CATALOG_ANOMALY_REVIEWED'", Long.class))
            .isEqualTo(warehouseId);
        // The audit metadata carries no note text.
        assertThat(jdbc.queryForObject("select metadata::text from staff_audit_events where action = 'CATALOG_ANOMALY_REVIEWED'", String.class))
            .doesNotContain("Netsis");
    }

    @Test
    void summaryAndSystemHealthCountOnlyUnreviewedCriticalAnomalies() throws Exception {
        Cookie admin = login("anomaly-admin@example.test", "AnomalyAdmin-Test-1234");
        assertThat(health(admin).path("status").asText()).isEqualTo("ok");

        insert("STOCK_JUMP", "WARNING", "-1 hours");
        assertThat(health(admin).path("status").asText()).as("warnings never page").isEqualTo("ok");

        long critical = insert("PRICE_ZERO", "CRITICAL", "-3 hours");
        JsonNode check = health(admin);
        assertThat(check.path("status").asText()).isEqualTo("warning");
        assertThat(check.path("metrics").path("critical").asLong()).isEqualTo(1);
        assertThat(check.path("metrics").path("warning").asLong()).isEqualTo(1);
        assertThat(check.path("metrics").path("oldest").asLong()).isGreaterThanOrEqualTo(3 * 3600 - 60);
        assertThat(check.path("href").asText()).isEqualTo("/veri-uyarilari");
        JsonNode summary = json.readTree(mvc.perform(get(BASE + "/summary").cookie(admin)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        assertThat(summary.path("unreviewedCritical").asLong()).isEqualTo(1);
        assertThat(summary.path("unreviewedWarning").asLong()).isEqualTo(1);
        assertThat(summary.path("unreviewedTotal").asLong()).isEqualTo(2);

        for (int i = 0; i < 9; i++) insert("STOCK_DROP", "CRITICAL", "-1 hours");
        assertThat(health(admin).path("status").asText()).isEqualTo("critical");

        jdbc.update("update catalog_anomalies set reviewed_at = now(), reviewed_by = ? where severity = 'CRITICAL'", adminId);
        assertThat(health(admin).path("status").asText()).isEqualTo("ok");
        assertThat(isReviewed(critical)).isTrue();
    }

    // ---- helpers ---------------------------------------------------------

    private JsonNode health(Cookie admin) throws Exception {
        JsonNode report = json.readTree(mvc.perform(get("/api/v1/admin/system-health").cookie(admin)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
        for (JsonNode check : report.path("checks")) if (check.path("key").asText().equals("catalog_anomalies")) return check;
        throw new AssertionError("catalog_anomalies check missing");
    }

    private JsonNode fetch(Cookie staff, String query) throws Exception {
        return json.readTree(mvc.perform(get(BASE + query).cookie(staff)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }

    private boolean isReviewed(long id) {
        return jdbc.queryForObject("select reviewed_at is not null from catalog_anomalies where id = ?", Boolean.class, id);
    }

    private Cookie csrf() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private Cookie login(String email, String password) {
        return new Cookie("29harf_staff", staffService.login(email, password, "anomaly-tests").sessionToken());
    }

    private void createStaff(String email, String role) {
        jdbc.update("delete from staff_accounts where normalized_email = ?", email);
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode("AnomalyRole-Test-1234"));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
    }

    private long insert(String type, String severity, String age) {
        return jdbc.queryForObject("""
            insert into catalog_anomalies(anomaly_type, severity, source, sku_code, product_name, old_value, new_value, created_at)
            values (?, ?, 'ERP_SYNC', 'SKU-X', 'Ürün X', 1, 2, now() + ?::interval) returning id
            """, Long.class, type, severity, age);
    }

    private List<Map<String, Object>> rows() {
        return jdbc.queryForList("select * from catalog_anomalies order by id");
    }

    private long adminProduct(String stock, String price) {
        jdbc.update("insert into catalog_categories(slug,name,is_active) values ('anomaly-test','Test',true) on conflict(slug) do nothing");
        String key = UUID.randomUUID().toString();
        return catalog.create(adminId, new AdminCatalogService.ProductInput("Anomali ürünü", "anomaly-" + key, "Test",
            "Test", "anomaly-test", "AN-" + key.substring(0, 8), "00000129", new BigDecimal(price), new BigDecimal(stock),
            new BigDecimal("20"), true)).id();
    }

    private long skuOf(long product) {
        return jdbc.queryForObject("select id from catalog_skus where product_id = ?", Long.class, product);
    }

    private AdminVariantService.Edit edit(AdminVariantService.Variant v, String price, String stock, boolean active) {
        return new AdminVariantService.Edit(v.version(), v.skuCode(), v.barcode(), new BigDecimal(price), new BigDecimal(stock),
            v.vatRate(), active);
    }

    private void paidUnfulfilledOrder(long sku) {
        Long account = jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash, email_verified_at)
            values ('an-buyer@example.test', 'an-buyer@example.test', 'x', now())
            on conflict (normalized_email) do update set email = excluded.email returning id
            """, Long.class);
        OffsetDateTime now = OffsetDateTime.now();
        Long cart = jdbc.queryForObject("insert into commerce_carts(customer_account_id, status) values (?, 'ABANDONED') returning id", Long.class, account);
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, shipping_method, terms_version, terms_accepted_at,
                quote_fingerprint, quoted_grand_total, step, expires_at, closed_at)
            values (?, ?, 'STANDARD', 'v1', ?, repeat('d', 64), 10, 'PAYMENT', ?, ?) returning id
            """, Long.class, account, cart, now, now.plusMinutes(30), now);
        String key = UUID.randomUUID().toString().replace("-", "");
        long order = jdbc.queryForObject("""
            insert into commerce_orders(order_key, account_id, checkout_draft_id, idempotency_key, status, fulfilment_status,
                currency, merchandise_gross, discount, shipping_gross, net_total, vat_total, grand_total, shipping_method,
                shipping_address_snapshot, billing_address_snapshot, terms_version, terms_accepted_at, quote_fingerprint,
                reservation_expires_at, paid_at)
            values (?, ?, ?, ?, 'PAID', 'UNFULFILLED', 'TRY', 10, 0, 0, 8.33, 1.67, 10, 'STANDARD', '{}'::jsonb, '{}'::jsonb,
                'v1', ?, repeat('e', 64), ?, ?) returning id
            """, Long.class, "ord_" + key, account, draft, "idem-" + key, now, now.plusMinutes(30), now);
        jdbc.update("""
            insert into commerce_order_lines(order_id, line_no, sku_id, sku_code, product_slug, product_name, quantity,
                unit_gross, vat_rate, original_gross, discount, net, vat, gross)
            values (?, 1, ?, 'AN', 'an', 'Anomali ürünü', 1, 10, 20, 10, 0, 8.33, 1.67, 10)
            """, order, sku);
    }
}
