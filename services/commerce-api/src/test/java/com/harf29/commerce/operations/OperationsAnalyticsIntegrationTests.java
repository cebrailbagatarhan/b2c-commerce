package com.harf29.commerce.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
class OperationsAnalyticsIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "ops-admin@example.test");
        registry.add("staff.bootstrap-password", () -> "OpsAdminStrongPass-123");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @BeforeEach
    void seed() {
        jdbc.update("delete from staff_sessions");
        jdbc.update("""
            delete from staff_account_roles
            where staff_account_id in (
                select id from staff_accounts
                where normalized_email <> 'ops-admin@example.test'
            )
            """);
        jdbc.update("""
            delete from staff_accounts
            where normalized_email <> 'ops-admin@example.test'
            """);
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
        jdbc.update("delete from notification_outbox");
        jdbc.update("delete from customer_access_events");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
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

        long accountId = account("forecast-customer@example.test");
        long skuId = sku();
        long cartId = cart(accountId);

        jdbc.update("""
            insert into customer_access_events(
                account_id, email_hash, event_type, client_hash, created_at
            )
            values
                (?, repeat('a',64), 'LOGIN_SUCCEEDED', repeat('b',64), now() - interval '1 day'),
                (?, repeat('a',64), 'LOGIN_FAILED', repeat('c',64), now() - interval '2 days')
            """, accountId, accountId);

        for (int day = 13; day >= 0; day--) {
            paidOrder(accountId, cartId, skuId, day);
        }

        jdbc.update("""
            insert into notification_outbox(
                event_key, account_id, recipient_email, template_key, payload
            )
            values (
                'ops-test-notification',
                ?,
                'forecast-customer@example.test',
                'ORDER_PAID',
                '{"orderKey":"ord_ops_0","token":"must-not-leak"}'::jsonb
            )
            """, accountId);
    }

    @Test
    void adminRequiresStaffSessionAndExposesOperationalViewsWithoutSecrets() throws Exception {
        mvc.perform(get("/api/v1/admin/overview"))
            .andExpect(status().isUnauthorized());

        MvcResult login = mvc.perform(
            post("/api/v1/admin/auth/login")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(
                    new Login("ops-admin@example.test", "OpsAdminStrongPass-123")
                ))
        ).andExpect(status().isOk()).andReturn();

        Cookie staffCookie = new Cookie("29harf_staff", cookieValue(login, "29harf_staff"));

        MvcResult overview = mvc.perform(
            get("/api/v1/admin/overview").cookie(staffCookie)
        ).andExpect(status().isOk()).andReturn();
        JsonNode overviewJson = json.readTree(overview.getResponse().getContentAsString());
        assertThat(overviewJson.path("membersTotal").asLong()).isEqualTo(1);
        assertThat(overviewJson.path("paidOrders7d").asLong()).isGreaterThanOrEqualTo(7);

        MvcResult members = mvc.perform(
            get("/api/v1/admin/members").cookie(staffCookie)
        ).andExpect(status().isOk()).andReturn();
        String memberBody = members.getResponse().getContentAsString();
        assertThat(memberBody).contains("forecast-customer@example.test");
        assertThat(memberBody).contains("lastLoginAt");
        assertThat(memberBody).doesNotContain("password_hash");

        MvcResult notifications = mvc.perform(
            get("/api/v1/admin/notifications").cookie(staffCookie)
        ).andExpect(status().isOk()).andReturn();
        String notificationBody = notifications.getResponse().getContentAsString();
        assertThat(notificationBody).contains("ops-test-notification");
        assertThat(notificationBody).doesNotContain("must-not-leak");
        assertThat(notificationBody).doesNotContain("payloadJson");
    }

    @Test
    void backendRolesSeparateSupportAndWarehouseData() throws Exception {
        createStaff("support@example.test", "SupportStrongPass-123", "SUPPORT");
        Cookie support = login("support@example.test", "SupportStrongPass-123");

        mvc.perform(get("/api/v1/admin/members").cookie(support))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/analytics/sales-forecast").cookie(support))
            .andExpect(status().isForbidden());

        createStaff("warehouse@example.test", "WarehouseStrongPass-123", "WAREHOUSE");
        Cookie warehouse = login("warehouse@example.test", "WarehouseStrongPass-123");

        mvc.perform(get("/api/v1/admin/analytics/demand-forecast").cookie(warehouse))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/members").cookie(warehouse))
            .andExpect(status().isForbidden());
    }

    @Test
    void forecastUsesOnlyPaidOrderHistoryAndReturnsDemandWhenSampleIsSufficient() throws Exception {
        Cookie staffCookie = login();

        MvcResult sales = mvc.perform(
            get("/api/v1/admin/analytics/sales-forecast").cookie(staffCookie)
        ).andExpect(status().isOk()).andReturn();
        JsonNode salesJson = json.readTree(sales.getResponse().getContentAsString());

        assertThat(salesJson.path("dataQuality").asText()).isIn("LOW", "MEDIUM", "HIGH");
        assertThat(salesJson.path("sampleDays").asInt()).isGreaterThanOrEqualTo(7);
        assertThat(salesJson.path("forecastRevenue7d").isNumber()).isTrue();
        assertThat(salesJson.path("forecastRevenue30d").isNumber()).isTrue();

        MvcResult demand = mvc.perform(
            get("/api/v1/admin/analytics/demand-forecast").cookie(staffCookie)
        ).andExpect(status().isOk()).andReturn();
        JsonNode first = json.readTree(demand.getResponse().getContentAsString()).get(0);

        assertThat(first.path("skuCode").asText()).isEqualTo("OPS-SKU-1");
        assertThat(first.path("dataQuality").asText()).isIn("LOW", "MEDIUM");
        assertThat(first.path("forecastUnits7d").isNumber()).isTrue();
        assertThat(first.path("stockCoverDays").isNumber()).isTrue();
    }

    @Test
    void invoicePreparationIsRoleAndCsrfProtectedAndCannotIssueDocuments() throws Exception {
        mvc.perform(get("/api/v1/admin/invoices")).andExpect(status().isUnauthorized());
        createStaff("invoice-support@example.test", "InvoiceSupportPass-123", "SUPPORT");
        Cookie support = login("invoice-support@example.test", "InvoiceSupportPass-123");
        mvc.perform(get("/api/v1/admin/invoices").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/invoices/ord_ops_0/prepare").cookie(support, csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken())).andExpect(status().isForbidden());
        Cookie admin = login();
        MvcResult listed = mvc.perform(get("/api/v1/admin/invoices?limit=1").cookie(admin)).andExpect(status().isOk()).andReturn();
        JsonNode response = json.readTree(listed.getResponse().getContentAsString());
        assertThat(response.path("providerConfigured").asBoolean()).isFalse();
        assertThat(response.path("issuanceEnabled").asBoolean()).isFalse();
        assertThat(response.path("items").size()).isEqualTo(1);
        assertThat(response.path("items").get(0).path("status").asText()).isEqualTo("NEEDS_INFORMATION");
        assertThat(listed.getResponse().getContentAsString()).doesNotContain("taxId", "billing_address_snapshot");
        mvc.perform(post("/api/v1/admin/invoices/ord_ops_0/prepare").cookie(admin)).andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/v1/admin/invoices/ord_ops_0/prepare").cookie(admin, csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())).andExpect(status().isOk());
        }
        assertThat(jdbc.queryForObject("select count(*) from invoice_preparations", Integer.class)).isEqualTo(1);
        mvc.perform(post("/api/v1/admin/invoices/missing-order/prepare").cookie(admin, csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken())).andExpect(status().isNotFound());
    }

    private Cookie login() throws Exception {
        return login("ops-admin@example.test", "OpsAdminStrongPass-123");
    }

    private Cookie login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(
            post("/api/v1/admin/auth/login")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Login(email, password)))
        ).andExpect(status().isOk()).andReturn();
        return new Cookie("29harf_staff", cookieValue(result, "29harf_staff"));
    }

    private void createStaff(String email, String password, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE')
            returning id
            """, Long.class, email, email, passwordEncoder.encode(password));
        jdbc.update("""
            insert into staff_account_roles(staff_account_id, role)
            values (?, ?)
            """, id, role);
    }

    private long account(String email) {
        Long id = jdbc.queryForObject("""
            insert into customer_accounts(
                email, normalized_email, password_hash, email_verified_at, status
            )
            values (?, ?, 'test-hash', now(), 'ACTIVE')
            returning id
            """, Long.class, email, email);
        return id == null ? 0L : id;
    }

    private long cart(long accountId) {
        Long id = jdbc.queryForObject("""
            insert into commerce_carts(customer_account_id, status)
            values (?, 'OPEN')
            returning id
            """, Long.class, accountId);
        return id == null ? 0L : id;
    }

    private long sku() {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('ops-brand', 'Ops Brand', 'ERP-OPS-BRAND')
            returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('ops-category', 'Ops Category', 1, true)
            returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision
            )
            values (
                'ERP-OPS-P-1', 'ops-product', ?, 'Ops Product',
                'Operations forecast fixture', true, 'PUBLISHED',
                now() - interval '30 days', 1
            )
            returning id
            """, Long.class, brand);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, product, category);
        Long sku = jdbc.queryForObject("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (
                ?, 'ERP-OPS-SKU-1', 'OPS-SKU-1', 'default', '8690000019001',
                'AD', 'TRY', 20.00, 100.00, 60.000, true, 1
            )
            returning id
            """, Long.class, product);
        return sku == null ? 0L : sku;
    }

    private void paidOrder(long accountId, long cartId, long skuId, int daysAgo) {
        BigDecimal total = BigDecimal.valueOf(100 + (13 - daysAgo) * 5L);
        OffsetDateTime paidAt = OffsetDateTime.now(ZoneOffset.UTC)
            .minusDays(daysAgo)
            .withHour(9)
            .withMinute(0)
            .withSecond(0)
            .withNano(0);

        Long draftId = jdbc.queryForObject("""
            insert into checkout_drafts(
                account_id, cart_id, shipping_method, terms_version,
                terms_accepted_at, quote_fingerprint, quoted_grand_total,
                step, expires_at, closed_at
            )
            values (
                ?, ?, 'STANDARD', 'terms-ops-v1', ?,
                repeat('d', 64), ?, 'PAYMENT', ?, ?
            )
            returning id
            """,
            Long.class,
            accountId,
            cartId,
            paidAt.minusMinutes(5),
            total,
            paidAt.plusMinutes(15),
            paidAt
        );

        Long orderId = jdbc.queryForObject("""
            insert into commerce_orders(
                order_key, account_id, checkout_draft_id, idempotency_key,
                status, currency, merchandise_gross, discount, shipping_gross,
                net_total, vat_total, grand_total, shipping_method,
                shipping_address_snapshot, billing_address_snapshot,
                terms_version, terms_accepted_at, quote_fingerprint,
                reservation_expires_at, paid_at, created_at, updated_at
            )
            values (
                ?, ?, ?, ?, 'PAID', 'TRY', ?, 0, 0,
                ?, 0, ?, 'STANDARD',
                '{}'::jsonb, '{}'::jsonb,
                'terms-ops-v1', ?, repeat('e', 64),
                ?, ?, ?, ?
            )
            returning id
            """,
            Long.class,
            "ord_ops_" + daysAgo,
            accountId,
            draftId,
            "idem-ops-" + daysAgo,
            total,
            total,
            total,
            paidAt.minusMinutes(5),
            paidAt.plusMinutes(15),
            paidAt,
            paidAt.minusMinutes(10),
            paidAt
        );

        jdbc.update("""
            insert into commerce_order_lines(
                order_id, line_no, sku_id, sku_code, product_slug, product_name,
                quantity, unit_gross, vat_rate, original_gross, discount, net, vat, gross
            )
            values (
                ?, 1, ?, 'OPS-SKU-1', 'ops-product', 'Ops Product',
                2.000, 50.00, 20.00, 100.00, 0, 83.33, 16.67, 100.00
            )
            """, orderId, skuId);
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, csrfToken());
    }

    private String csrfToken() {
        return "ops-analytics-csrf-token-integration";
    }

    private String cookieValue(MvcResult result, String name) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotBlank();
        String prefix = name + "=";
        int start = setCookie.indexOf(prefix);
        assertThat(start).isGreaterThanOrEqualTo(0);
        start += prefix.length();
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }

    private record Login(String email, String password) {}
}
