package com.harf29.commerce.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
        registry.add("account.session-cookie-name", () -> "29harf_customer_ops");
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
    void variantArchivingPreservesHistoricalOrderSnapshots() throws Exception {
        long skuId=jdbc.queryForObject("select id from catalog_skus where sku_code='OPS-SKU-1'",Long.class);
        long productId=jdbc.queryForObject("select product_id from catalog_skus where id=?",Long.class,skuId);
        var before=jdbc.queryForList("select order_id,line_no,sku_code,product_name,unit_gross,gross from commerce_order_lines order by order_id,line_no");
        assertThat(before).isNotEmpty();
        jdbc.update("update catalog_products set source_kind='ADMIN' where id=?",productId);
        jdbc.update("update catalog_skus set source_kind='ADMIN' where id=?",skuId);
        long version=jdbc.queryForObject("select management_version from catalog_skus where id=?",Long.class,skuId);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/admin/catalog/products/"+productId+"/variants/"+skuId)
            .cookie(login(),csrfCookie()).header(AccountCsrfFilter.HEADER_NAME,csrfToken()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("version",version,"skuCode","UPDATED-OPS-SKU","barcode","000123",
                "publicPrice",75,"stockQuantity",60,"vatRate",20,"active",false)))).andExpect(status().isOk());
        assertThat(jdbc.queryForList("select order_id,line_no,sku_code,product_name,unit_gross,gross from commerce_order_lines order by order_id,line_no")).isEqualTo(before);
        assertThat(jdbc.queryForObject("select is_active from catalog_skus where id=?",Boolean.class,skuId)).isFalse();
    }

    @Test
    void catalogSearchFindsOlderProductsAndSecondarySkuCodesBeyond500() throws Exception {
        Cookie admin = login();
        long original = jdbc.queryForObject("select id from catalog_products where slug='ops-product'", Long.class);
        jdbc.update("update catalog_products set updated_at=now()-interval '1 year' where id=?", original);
        jdbc.update("""
            insert into catalog_products(erp_product_id, slug, name, source_revision)
            select 'CAT-'||n, 'catalog-'||n, 'Bulk product '||n, 1 from generate_series(1, 510) n
            """);
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, 'EXTRA-SKU', 'SECONDARY-001', 'extra', '0000012345678', 'AD', 'TRY', 20, 5, 1, false, 1)
            """, original);
        JsonNode search = catalogSearch(admin, "q=0000012345678");
        assertThat(search.path("total").asInt()).isEqualTo(1);
        assertThat(search.path("items").get(0).path("id").asLong()).isEqualTo(original);
        assertThat(search.path("items").get(0).path("skuCode").asText()).isEqualTo("OPS-SKU-1");
        assertThat(catalogSearch(admin, "q=SECONDARY-001").path("total").asInt()).isEqualTo(1);
        assertThat(catalogSearch(admin, "page=20&size=25").path("items").size()).isEqualTo(11);
        MvcResult codes = mvc.perform(get("/api/v1/admin/catalog/products/" + original + "/codes").cookie(admin)).andExpect(status().isOk()).andReturn();
        assertThat(codes.getResponse().getContentAsString()).contains("0000012345678", "SECONDARY-001");
        // Wildcards are treated as literal input, not as an unrestricted match.
        MvcResult literal = mvc.perform(get("/api/v1/admin/catalog/products/search").param("q", "%_").cookie(admin)).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(literal.getResponse().getContentAsString()).path("total").asInt()).isZero();
        for (String invalid : new String[]{"size=101", "page=-1", "quality=INVALID", "source=INVALID", "publication=INVALID"}) {
            mvc.perform(get("/api/v1/admin/catalog/products/search?" + invalid).cookie(admin)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void catalogCodesPreserveZerosRejectInvalidInputAndKeepErpOwnership() throws Exception {
        Cookie admin = login();
        JsonNode created = json.readTree(mvc.perform(post("/api/v1/admin/catalog/products").cookie(admin, csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()).contentType(MediaType.APPLICATION_JSON)
            .content(catalogInput("manual-code", "00129", "0000012345678"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long id = created.path("id").asLong();
        assertThat(created.path("barcode").asText()).isEqualTo("0000012345678");
        assertThat(created.path("skuCode").asText()).isEqualTo("00129");
        mvc.perform(post("/api/v1/admin/catalog/products").cookie(admin, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON).content(catalogInput("duplicate-code", "00129", ""))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from catalog_products where slug='duplicate-code'", Long.class)).isZero();
        for (String invalid : new String[]{"X".repeat(97), "123\n456", "123\t456"}) {
            mvc.perform(patch("/api/v1/admin/catalog/products/" + id).cookie(admin, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("barcode", invalid)))).andExpect(status().isBadRequest());
        }
        mvc.perform(patch("/api/v1/admin/catalog/products/" + id).cookie(admin, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON).content("{\"barcode\":\"\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select barcode from catalog_skus where product_id=?", String.class, id)).isNull();
        long erpId = jdbc.queryForObject("select id from catalog_products where slug='ops-product'", Long.class);
        mvc.perform(patch("/api/v1/admin/catalog/products/" + erpId).cookie(admin, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Must roll back\",\"barcode\":\"999\"}")).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select name from catalog_products where id=?", String.class, erpId)).isEqualTo("Ops Product");
        assertThat(jdbc.queryForObject("select barcode from catalog_skus where product_id=?", String.class, erpId)).isEqualTo("8690000019001");
    }

    @Test
    void catalogQualityFiltersAndExportUseTheSameScopeAndProtectRoles() throws Exception {
        mvc.perform(get("/api/v1/admin/catalog/products/search")).andExpect(status().isUnauthorized());
        Cookie admin = login();
        JsonNode manual = json.readTree(mvc.perform(post("/api/v1/admin/catalog/products").cookie(admin, csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()).contentType(MediaType.APPLICATION_JSON)
            .content(catalogInput("manual-duplicate-barcode", "MANUAL-000", "8690000019001"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(manual.path("qualityIssues").toString()).contains("DUPLICATE_BARCODE", "MISSING_IMAGE", "MISSING_DESCRIPTION", "NO_STOCK");
        assertThat(catalogSearch(admin, "quality=DUPLICATE_BARCODE").path("total").asInt()).isEqualTo(2);
        assertThat(catalogSearch(admin, "quality=NO_STOCK&source=ADMIN&publication=DRAFT&category=ops-category").path("total").asInt()).isEqualTo(1);
        assertThat(catalogSearch(admin, "quality=MISSING_BARCODE").path("total").asInt()).isZero();
        MvcResult export = mvc.perform(get("/api/v1/admin/catalog/products/export?quality=DUPLICATE_BARCODE&source=ADMIN").cookie(admin)).andExpect(status().isOk()).andReturn();
        JsonNode data = json.readTree(export.getResponse().getContentAsString());
        assertThat(data.path("total").asInt()).isEqualTo(1);
        assertThat(data.path("items").get(0).path("skuCode").asText()).isEqualTo("MANUAL-000");
        // ERP may attach the only image to a SKU rather than directly to the product.
        jdbc.update("""
            insert into catalog_product_images(sku_id, storage_key, cdn_url, media_type, byte_size, width, height)
            select id, 'quality-sku-image', 'https://images.example.test/quality.jpg', 'image/jpeg', 100, 10, 10
            from catalog_skus where sku_code='OPS-SKU-1'
            """);
        assertThat(catalogSearch(admin, "quality=MISSING_IMAGE&source=ERP").path("total").asInt()).isZero();
        assertThat(catalogSearch(admin, "quality=MISSING_IMAGE&source=ADMIN").path("total").asInt()).isEqualTo(1);
        createStaff("catalog-support@example.test", "CatalogSupportPass-123", "SUPPORT");
        Cookie support = login("catalog-support@example.test", "CatalogSupportPass-123");
        for (String endpoint : new String[]{"products/search", "products/export", "products/" + manual.path("id").asLong() + "/codes"}) {
            mvc.perform(get("/api/v1/admin/catalog/" + endpoint).cookie(support)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/v1/admin/catalog/products").cookie(admin).contentType(MediaType.APPLICATION_JSON)
            .content(catalogInput("no-csrf", "CSRF-000", ""))).andExpect(status().isForbidden());
    }

    @Test
    void catalogExportRefusesTruncationAbove5000Products() throws Exception {
        jdbc.update("""
            insert into catalog_products(erp_product_id, slug, name, source_revision)
            select 'EXPORT-'||n, 'export-'||n, 'Export product '||n, 1 from generate_series(1, 5000) n
            """);
        mvc.perform(get("/api/v1/admin/catalog/products/export").cookie(login())).andExpect(status().isUnprocessableEntity());
    }

    private JsonNode catalogSearch(Cookie staff, String params) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/admin/catalog/products/search?" + params).cookie(staff)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private String catalogInput(String slug, String sku, String barcode) throws Exception {
        return json.writeValueAsString(java.util.Map.of("name", "Manual product", "slug", slug, "brandName", "Ops Brand", "categorySlug", "ops-category",
            "skuCode", sku, "barcode", barcode, "publicPrice", 12.50, "stockQuantity", 0, "vatRate", 20, "published", false));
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


    @Autowired com.harf29.commerce.returns.ReturnService returnService;
    @Autowired com.harf29.commerce.orderops.OrderOperationsService orderOps;
    @Autowired com.harf29.commerce.account.TokenCodec tokens;

    private long buyerId() { return jdbc.queryForObject("select id from customer_accounts where email='forecast-customer@example.test'",Long.class); }
    private Cookie buyerCookie(long accountId) {
        String token=tokens.randomToken();
        jdbc.update("insert into customer_sessions(account_id,token_hash,expires_at) values(?,?,now()+interval '1 hour')",accountId,tokens.sha256(token));
        return new Cookie("29harf_customer_ops",token);
    }
    private com.harf29.commerce.returns.ReturnService.CreateInput request(String key,String quantity) {
        return new com.harf29.commerce.returns.ReturnService.CreateInput(key,"DAMAGED","Test müşteri açıklaması",java.util.List.of(new com.harf29.commerce.returns.ReturnService.LineInput(1,new BigDecimal(quantity))));
    }

    @Test
    void returnApiChecksOwnershipCsrfAndRolesAndKeepsPaymentAndStockUntouched() throws Exception {
        String url="/api/v1/account/orders/ord_ops_0/returns";
        Cookie customer=buyerCookie(buyerId());
        var body=request(java.util.UUID.randomUUID().toString(),"1");
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(post(url).cookie(customer).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isForbidden());
        Cookie other=buyerCookie(account("other-return@example.test"));
        mvc.perform(get(url).cookie(other)).andExpect(status().isNotFound());
        mvc.perform(post(url).cookie(other,csrfCookie()).header(AccountCsrfFilter.HEADER_NAME,csrfToken()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isNotFound());
        MvcResult created=mvc.perform(post(url).cookie(customer,csrfCookie()).header(AccountCsrfFilter.HEADER_NAME,csrfToken()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isOk()).andReturn();
        String returnKey=json.readTree(created.getResponse().getContentAsString()).path("returnKey").asText();
        mvc.perform(post(url).cookie(customer,csrfCookie()).header(AccountCsrfFilter.HEADER_NAME,csrfToken()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from return_requests",Integer.class)).isEqualTo(1);
        assertThat(returnService.customer(buyerId(),"ord_ops_0").lines().getFirst().availableQuantity()).isEqualByComparingTo("1");
        createStaff("content-return@example.test","ContentStrongPass-123","CONTENT");
        Cookie content=login("content-return@example.test","ContentStrongPass-123");
        for(String target:java.util.List.of("/api/v1/admin/returns","/api/v1/admin/returns/"+returnKey,"/api/v1/admin/orders/ord_ops_0","/api/v1/admin/order-search")) {
            mvc.perform(get(target)).andExpect(status().isUnauthorized());
            mvc.perform(get(target).cookie(content)).andExpect(status().isForbidden());
        }
        Cookie admin=login();
        String transition="/api/v1/admin/returns/"+returnKey+"/transition";
        mvc.perform(post(transition).cookie(admin).contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"status\":\"APPROVED\"}")).andExpect(status().isForbidden());
        mvc.perform(post(transition).cookie(content,csrfCookie()).header(AccountCsrfFilter.HEADER_NAME,csrfToken()).contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"status\":\"APPROVED\"}")).andExpect(status().isForbidden());
        for(String state:java.util.List.of("APPROVED","RECEIVED")) {
            int version="APPROVED".equals(state)?0:1;
            mvc.perform(post(transition).cookie(admin,csrfCookie()).header(AccountCsrfFilter.HEADER_NAME,csrfToken()).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new com.harf29.commerce.returns.ReturnService.Transition(version,state,"Test müşteri mesajı")))).andExpect(status().isOk());
        }
        assertThat(returnService.get(returnKey).refundStatus()).isEqualTo("WAITING_PROVIDER");
        assertThat(returnService.get(returnKey).refundEnabled()).isFalse();
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where sku_code='OPS-SKU-1'",BigDecimal.class)).isEqualByComparingTo("60");
        assertThat(jdbc.queryForObject("select count(*) from payment_attempts",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select status from commerce_orders where order_key='ord_ops_0'",String.class)).isEqualTo("PAID");
        mvc.perform(get(url).cookie(customer)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/returns?status=RECEIVED&page=0").cookie(admin)).andExpect(status().isOk());
    }

    @Test
    void returnsSerializeQuantityAndEnforceVersionsAndValidation() throws Exception {
        long buyer=buyerId();long staff=jdbc.queryForObject("select id from staff_accounts where normalized_email='ops-admin@example.test'",Long.class);
        var start=new java.util.concurrent.CountDownLatch(1);var success=new java.util.concurrent.atomic.AtomicInteger();var rejected=new java.util.concurrent.atomic.AtomicInteger();
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            Runnable work=()->{try{start.await();returnService.create(buyer,"ord_ops_0",request(java.util.UUID.randomUUID().toString(),"2"));success.incrementAndGet();}catch(org.springframework.web.server.ResponseStatusException e){if(e.getStatusCode().value()!=409)throw e;rejected.incrementAndGet();}catch(InterruptedException e){throw new RuntimeException(e);}};
            var a=pool.submit(work);var b=pool.submit(work);start.countDown();a.get();b.get();
        }
        assertThat(success.get()).isEqualTo(1);assertThat(rejected.get()).isEqualTo(1);
        var first=returnService.customer(buyer,"ord_ops_0").requests().getFirst();
        org.assertj.core.api.Assertions.assertThatThrownBy(()->returnService.transition(first.returnKey(),new com.harf29.commerce.returns.ReturnService.Transition(0,"REJECTED",""),staff)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        returnService.transition(first.returnKey(),new com.harf29.commerce.returns.ReturnService.Transition(0,"REJECTED","Ürün talebi test için reddedildi."),staff);
        assertThat(returnService.customer(buyer,"ord_ops_0").lines().getFirst().availableQuantity()).isEqualByComparingTo("2");
        var input=request(java.util.UUID.randomUUID().toString(),"0.5");var second=returnService.create(buyer,"ord_ops_0",input);
        org.assertj.core.api.Assertions.assertThatThrownBy(()->returnService.create(buyer,"ord_ops_0",request(input.requestKey(),"1"))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(()->returnService.transition(second.returnKey(),new com.harf29.commerce.returns.ReturnService.Transition(1,"APPROVED",""),staff)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        returnService.withdraw(buyer,"ord_ops_0",second.returnKey(),0);
        assertThat(returnService.customer(buyer,"ord_ops_0").lines().getFirst().availableQuantity()).isEqualByComparingTo("2");
        for(String quantity:java.util.List.of("0","-1","0.0001","3")) org.assertj.core.api.Assertions.assertThatThrownBy(()->returnService.create(buyer,"ord_ops_0",request(java.util.UUID.randomUUID().toString(),quantity))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        jdbc.update("update commerce_orders set status='AWAITING_PAYMENT' where order_key='ord_ops_0'");
        org.assertj.core.api.Assertions.assertThatThrownBy(()->returnService.create(buyer,"ord_ops_0",request(java.util.UUID.randomUUID().toString(),"1"))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    void orderDetailsNotesAssignmentAndSearchAreStaffOnlyAndVersioned() throws Exception {
        Cookie admin=login();Cookie buyer=buyerCookie(buyerId());
        String url="/api/v1/admin/orders/ord_ops_0";
        // A customer cookie does not authenticate a staff endpoint.
        mvc.perform(get(url).cookie(buyer)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/order-search?q=ord_ops_0&status=PAID").cookie(admin)).andExpect(status().isOk());
        assertThat(orderOps.search("ord_ops_0","PAID",null,null,0).total()).isEqualTo(1);
        assertThat(orderOps.search("%","",null,null,0).total()).isZero();
        org.assertj.core.api.Assertions.assertThatThrownBy(()->orderOps.search("","",java.time.LocalDate.of(2026,10,1),java.time.LocalDate.of(2026,9,1),0)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        long staff=jdbc.queryForObject("select id from staff_accounts where normalized_email='ops-admin@example.test'",Long.class);
        var note=new com.harf29.commerce.orderops.OrderOperationsService.NoteInput(java.util.UUID.randomUUID().toString(),"İÇ NOT — müşteri görmemeli");
        mvc.perform(post(url+"/notes").cookie(admin).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(note))).andExpect(status().isForbidden());
        orderOps.note("ord_ops_0",staff,note);orderOps.note("ord_ops_0",staff,note);
        assertThat(orderOps.get("ord_ops_0").notes()).hasSize(1);
        MvcResult owned=mvc.perform(get("/api/v1/account/orders/ord_ops_0").cookie(buyer)).andExpect(status().isOk()).andReturn();
        assertThat(owned.getResponse().getContentAsString()).doesNotContain("İÇ NOT", "staffEmail", "assigned_staff_id");
        assertThat(orderOps.assign("ord_ops_0",staff,new com.harf29.commerce.orderops.OrderOperationsService.AssignmentInput(0,true)).version()).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(()->orderOps.assign("ord_ops_0",staff,new com.harf29.commerce.orderops.OrderOperationsService.AssignmentInput(0,false))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(orderOps.assign("ord_ops_0",staff,new com.harf29.commerce.orderops.OrderOperationsService.AssignmentInput(1,false)).staffId()).isNull();
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action='ORDER_NOTE_ADDED' and target_key='ord_ops_0'",Integer.class)).isEqualTo(1);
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
