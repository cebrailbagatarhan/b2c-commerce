package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.util.HashMap;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CatalogHealthIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String CSRF = "catalog-health-csrf-token";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "health-root@example.test");
        registry.add("staff.bootstrap-password", () -> "HealthRootStrongPass-123");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_cathealth");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;

    private int seq;

    @BeforeEach
    void reset() {
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_account_roles where staff_account_id in (select id from staff_accounts where normalized_email <> 'health-root@example.test')");
        jdbc.update("delete from staff_accounts where normalized_email <> 'health-root@example.test'");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("insert into catalog_categories(slug, name) values ('genel', 'Genel')");
    }

    @Test
    void reportsEachRuleAndDrillDownMatchesTheProductList() throws Exception {
        seq = 0;
        complete("ok-1");
        long noImage = complete("no-image"); jdbc.update("delete from catalog_product_images where product_id = ?", noImage);
        long noDesc = complete("no-desc"); jdbc.update("update catalog_products set description = '  ' where id = ?", noDesc);
        long noCat = complete("no-cat"); jdbc.update("delete from catalog_product_categories where product_id = ?", noCat);
        long noBarcode = complete("no-barcode"); jdbc.update("update catalog_skus set barcode = null where product_id = ?", noBarcode);
        long dupA = complete("dup-a"); long dupB = complete("dup-b");
        jdbc.update("update catalog_skus set barcode = '8690000000001' where product_id in (?, ?)", dupA, dupB);
        long zeroPrice = complete("zero-price"); jdbc.update("update catalog_skus set public_price = 0 where product_id = ?", zeroPrice);
        long noStock = complete("no-stock"); jdbc.update("update catalog_skus set stock_quantity = 0 where product_id = ?", noStock);
        long longName = complete("long-name"); jdbc.update("update catalog_products set name = repeat('U', 121) where id = ?", longName);
        // A DRAFT with every defect must not be counted: the report covers published products only.
        long draft = complete("draft-all-defects");
        jdbc.update("update catalog_products set publication_status = 'DRAFT', published_at = null, description = null where id = ?", draft);
        jdbc.update("delete from catalog_product_images where product_id = ?", draft);

        seed("health-content@example.test", "CONTENT");
        seed("health-support@example.test", "SUPPORT");
        Cookie content = login("health-content@example.test");
        Cookie admin = login("health-root@example.test", "HealthRootStrongPass-123");

        mvc.perform(get("/api/v1/admin/catalog-health").cookie(login("health-support@example.test"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/catalog-health")).andExpect(status().isUnauthorized());

        for (Cookie who : new Cookie[] {content, admin}) {
            JsonNode report = json.readTree(mvc.perform(get("/api/v1/admin/catalog-health").cookie(who))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            Map<String, Long> counts = new HashMap<>();
            for (JsonNode rule : report.path("rules")) {
                counts.put(rule.path("code").asText(), rule.path("count").asLong());
                // Drill-down: the list filter with the same publication/quality returns the same number.
                JsonNode list = json.readTree(mvc.perform(get("/api/v1/admin/catalog/products/search")
                    .param("publication", rule.path("publication").asText()).param("quality", rule.path("quality").asText())
                    .cookie(who)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
                assertThat(list.path("total").asLong()).as(rule.path("code").asText()).isEqualTo(rule.path("count").asLong());
                assertThat(rule.path("href").asText()).startsWith("/urunler?publication=PUBLISHED&quality=");
            }
            assertThat(counts).containsEntry("MISSING_IMAGE", 1L).containsEntry("MISSING_DESCRIPTION", 1L)
                .containsEntry("MISSING_CATEGORY", 1L).containsEntry("MISSING_BARCODE", 1L)
                .containsEntry("DUPLICATE_BARCODE", 2L).containsEntry("MISSING_PRICE", 1L)
                .containsEntry("NO_STOCK_ACTIVE", 1L).containsEntry("LONG_NAME", 1L);
            assertThat(report.path("publishedProducts").asLong()).isEqualTo(10);
            assertThat(report.path("totalIssues").asLong()).isEqualTo(9);
        }
    }

    @Test
    void inactiveProductWithoutStockIsNotReportedAsActiveStockOut() throws Exception {
        seq = 0;
        long id = complete("inactive-no-stock");
        jdbc.update("update catalog_skus set stock_quantity = 0, is_active = false where product_id = ?", id);
        jdbc.update("update catalog_products set is_active = false where id = ?", id);
        JsonNode report = json.readTree(mvc.perform(get("/api/v1/admin/catalog-health").cookie(login("health-root@example.test", "HealthRootStrongPass-123")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode rule : report.path("rules")) {
            if (rule.path("code").asText().equals("NO_STOCK_ACTIVE")) assertThat(rule.path("count").asLong()).isZero();
        }
    }

    // ---- fixtures --------------------------------------------------------

    /** A published, active, fully complete product with one SKU and one image. */
    private long complete(String slug) {
        int n = ++seq;
        Long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active, publication_status, published_at, source_revision)
            values (?, ?, ?, 'Açıklama', true, 'PUBLISHED', now(), 1) returning id
            """, Long.class, "ERP-H-" + n, slug, "Ürün " + slug);
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, 'default', ?, 'AD', 'TRY', 20, 10, 5, true, 1)
            """, id, "ERP-HS-" + n, "SKU-H-" + n, String.format("869000100%04d", n));
        jdbc.update("insert into catalog_product_categories(product_id, category_id, is_primary) select ?, id, true from catalog_categories where slug = 'genel'", id);
        jdbc.update("""
            insert into catalog_product_images(product_id, storage_key, cdn_url, media_type, byte_size, width, height)
            values (?, ?, 'https://cdn.example.test/x.jpg', 'image/jpeg', 1000, 100, 100)
            """, id, "health/" + n + ".jpg");
        return id;
    }

    private void seed(String email, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode("HealthStaffPass-123"));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
    }

    private Cookie login(String email) throws Exception {
        return login(email, "HealthStaffPass-123");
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
