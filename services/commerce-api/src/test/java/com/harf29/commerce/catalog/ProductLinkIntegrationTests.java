package com.harf29.commerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.staff.StaffService;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ProductLinkIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "links@example.test");
        registry.add("staff.bootstrap-password", () -> "Product-Links-1234");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
    }

    static final String CSRF = "product-link-csrf-123456789";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired StaffService staffService;

    long staff;
    long main;

    @BeforeEach
    void seed() {
        jdbc.update("delete from catalog_product_links");
        jdbc.update("delete from staff_audit_events where action = 'CATALOG_PRODUCT_LINKS_UPDATE'");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        staff = jdbc.queryForObject("select id from staff_accounts where normalized_email='links@example.test'", Long.class);
        setRoles("ADMIN", "MANAGEMENT");
        main = product("main", true, "PUBLISHED");
        sku(main, "main-sku", "10.00", 5);
    }

    @AfterEach
    void restoreRoles() {
        setRoles("ADMIN", "MANAGEMENT");
    }

    @Test
    void rolesOrderCapAuditAndValidationAreEnforced() throws Exception {
        long a = linkable("a");
        long b = linkable("b");
        long c = linkable("c");

        setRoles("SUPPORT");
        replace(main, a).andExpect(status().isForbidden());
        mvc.perform(get(adminPath(main)).cookie(session())).andExpect(status().isForbidden());
        setRoles("WAREHOUSE");
        replace(main, a).andExpect(status().isForbidden());

        for (String role : List.of("CONTENT", "MANAGEMENT", "ADMIN")) {
            setRoles(role);
            replace(main).andExpect(status().isOk()); // empty list is fine
        }
        assertThat(count("catalog_product_links")).isZero();

        setRoles("CONTENT");
        JsonNode saved = body(replace(main, c, a, b).andExpect(status().isOk()));
        assertThat(slugs(saved)).containsExactly("link-c", "link-a", "link-b");
        assertThat(saved.get(0).path("position").asInt()).isEqualTo(1);
        assertThat(count("staff_audit_events where action = 'CATALOG_PRODUCT_LINKS_UPDATE'")).isEqualTo(1);

        // Reorder + remove, same content again is a no-op without a second audit event.
        JsonNode reordered = body(replace(main, b, c).andExpect(status().isOk()));
        assertThat(slugs(reordered)).containsExactly("link-b", "link-c");
        assertThat(count("staff_audit_events where action = 'CATALOG_PRODUCT_LINKS_UPDATE'")).isEqualTo(2);
        replace(main, b, c).andExpect(status().isOk());
        assertThat(count("staff_audit_events where action = 'CATALOG_PRODUCT_LINKS_UPDATE'")).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
            select metadata::text from staff_audit_events where action = 'CATALOG_PRODUCT_LINKS_UPDATE'
            order by id desc limit 1
            """, String.class)).contains("before").contains("after");

        JsonNode listed = body(mvc.perform(get(adminPath(main)).cookie(session())).andExpect(status().isOk()));
        assertThat(slugs(listed)).containsExactly("link-b", "link-c");

        // Validation: self, duplicate, unknown product, cap of 12, unknown owner.
        replace(main, main).andExpect(status().isBadRequest());
        replace(main, a, a).andExpect(status().isBadRequest());
        replace(main, 999_999_999L).andExpect(status().isBadRequest());
        replace(999_999_999L, a).andExpect(status().isNotFound());
        List<Long> thirteen = new ArrayList<>();
        for (int i = 0; i < 13; i++) thirteen.add(linkable("cap" + i));
        replace(main, thirteen.stream().mapToLong(Long::longValue).toArray()).andExpect(status().isBadRequest());
        replace(main, thirteen.subList(0, 12).stream().mapToLong(Long::longValue).toArray()).andExpect(status().isOk());
        assertThat(count("catalog_product_links")).isEqualTo(12);
        // Failed requests left the previous list intact.
        replace(main, thirteen.stream().mapToLong(Long::longValue).toArray()).andExpect(status().isBadRequest());
        assertThat(count("catalog_product_links")).isEqualTo(12);
    }

    @Test
    void publicRailShowsOnlyPublishedVisiblePricedProductsInOrderAndIsEmptyOtherwise() throws Exception {
        long visible = linkable("v");
        long draft = product("draft", true, "DRAFT");
        sku(draft, "draft-sku", "5.00", 5);
        long hidden = product("hidden", false, "PUBLISHED");
        sku(hidden, "hidden-sku", "5.00", 5);
        long scheduled = linkable("sched");
        jdbc.update("update catalog_products set published_at = now() + interval '1 day' where id = ?", scheduled);
        long unpriced = product("unpriced", true, "PUBLISHED");
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency, vat_rate,
                public_price, stock_quantity, is_active, source_revision, source_kind)
            values (?, 'ERP-UNP', 'unp', 'unp', 'AD', 'TRY', 20, null, 5, true, 1, 'ADMIN')
            """, unpriced);
        long second = linkable("second");

        replace(main, scheduled, draft, visible, hidden, unpriced, second).andExpect(status().isOk());

        JsonNode rail = publicRail("main-product");
        assertThat(slugs(rail, "slug")).containsExactly("link-v", "link-second");
        assertThat(rail.get(0).path("publicPrice").decimalValue()).isEqualByComparingTo("25.00");

        // Unpublishing a linked product removes it immediately (no caching).
        jdbc.update("update catalog_products set publication_status = 'DRAFT' where id = ?", visible);
        assertThat(slugs(publicRail("main-product"), "slug")).containsExactly("link-second");

        // Unpublished owner or product without links: empty list, never an error.
        jdbc.update("update catalog_products set publication_status = 'DRAFT' where id = ?", main);
        assertThat(publicRail("main-product")).isEmpty();
        assertThat(publicRail("link-second")).isEmpty();
        assertThat(publicRail("no-such-product")).isEmpty();
        mvc.perform(get("/api/v1/catalog/products/Bad_Slug/complementary")).andExpect(status().isBadRequest());
    }

    private JsonNode publicRail(String slug) throws Exception {
        return body(mvc.perform(get("/api/v1/catalog/products/" + slug + "/complementary")).andExpect(status().isOk()));
    }

    private ResultActions replace(long productId, long... ids) throws Exception {
        List<Long> body = new ArrayList<>();
        for (long id : ids) body.add(id);
        return mvc.perform(put(adminPath(productId))
            .cookie(session(), new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
            .header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("productIds", body))));
    }

    private static String adminPath(long productId) {
        return "/api/v1/admin/catalog/products/" + productId + "/complementary";
    }

    private Cookie session() {
        return new Cookie("29harf_staff",
            staffService.login("links@example.test", "Product-Links-1234", "link-tests").sessionToken());
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private static List<String> slugs(JsonNode items) {
        return slugs(items, "slug");
    }

    private static List<String> slugs(JsonNode items, String field) {
        List<String> result = new ArrayList<>();
        items.forEach(item -> result.add(item.path(field).asText()));
        return result;
    }

    private long count(String fromAndWhere) {
        return jdbc.queryForObject("select count(*) from " + fromAndWhere, Long.class);
    }

    private void setRoles(String... roles) {
        jdbc.update("delete from staff_account_roles where staff_account_id = ?", staff);
        for (String role : roles) {
            jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", staff, role);
        }
    }

    /** Published, visible, priced product with a primary category, as the storefront requires. */
    private long linkable(String key) {
        long id = product("link-" + key, true, "PUBLISHED");
        sku(id, "sku-" + key, "25.00", 3);
        return id;
    }

    private long product(String slugKey, boolean active, String publication) {
        String slug = slugKey.equals("main") ? "main-product" : slugKey.startsWith("link-") ? slugKey : "p-" + slugKey;
        long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active,
                publication_status, published_at, source_revision, source_kind)
            values (?, ?, ?, 'x', ?, ?, case when ? = 'PUBLISHED' then now() - interval '1 minute' else null end, 1, 'ADMIN')
            returning id
            """, Long.class, "ERP-" + UUID.randomUUID(), slug, "Ürün " + slugKey, active, publication, publication);
        jdbc.update("insert into catalog_categories(slug,name,is_active) values ('link-cat','Link',true) on conflict(slug) do nothing");
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, is_primary, sort_order)
            select ?, id, true, 0 from catalog_categories where slug = 'link-cat'
            """, id);
        return id;
    }

    private void sku(long product, String code, String price, int stock) {
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision, source_kind)
            values (?, ?, ?, ?, 'AD', 'TRY', 20.00, ?::numeric, ?, true, 1, 'ADMIN')
            """, product, "ERP-" + code + "-" + UUID.randomUUID(), code + "-" + UUID.randomUUID(), code, price, stock);
    }
}
