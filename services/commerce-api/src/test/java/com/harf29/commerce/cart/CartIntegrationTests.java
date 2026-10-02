package com.harf29.commerce.cart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.account.TokenCodec;
import jakarta.servlet.http.Cookie;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
class CartIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("cart.cookie-name", () -> "29harf_cart");
        registry.add("cart.cookie-secure", () -> "false");
        registry.add("cart.max-line-quantity", () -> "20");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired CartService carts;
    @Autowired TokenCodec tokens;

    @BeforeEach
    void cleanAndSeed() {
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from pricing_coupon_redemptions");
        jdbc.update("delete from pricing_coupons");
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
        seedProduct();
    }

    @Test
    void guestCartPersistsIsIsolatedAndSurfacesPriceAndStockChanges() throws Exception {
        mvc.perform(
            post("/api/v1/cart/items")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"skuCode\":\"CART-SKU-1\",\"quantity\":1}")
        ).andExpect(status().isForbidden());

        MvcResult added = mvc.perform(
            post("/api/v1/cart/items")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"skuCode\":\"CART-SKU-1\",\"quantity\":1}")
        ).andExpect(status().isOk()).andReturn();

        String guestToken = cookieValue(added, "29harf_cart");
        assertThat(guestToken).isNotBlank();
        JsonNode addedJson = json.readTree(added.getResponse().getContentAsString());
        assertThat(addedJson.path("itemCount").asInt()).isEqualTo(1);
        assertThat(addedJson.path("quote").path("grandTotal").decimalValue())
            .isEqualByComparingTo("179.90");

        MvcResult persisted = mvc.perform(
            get("/api/v1/cart").cookie(new Cookie("29harf_cart", guestToken))
        ).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(persisted.getResponse().getContentAsString())
            .path("itemCount").asInt()).isEqualTo(1);

        MvcResult isolated = mvc.perform(get("/api/v1/cart"))
            .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(isolated.getResponse().getContentAsString())
            .path("itemCount").asInt()).isZero();

        MvcResult quantity = mvc.perform(
            put("/api/v1/cart/items/CART-SKU-1")
                .cookie(new Cookie("29harf_cart", guestToken), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":3}")
        ).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(quantity.getResponse().getContentAsString())
            .path("itemCount").asInt()).isEqualTo(3);

        jdbc.update("""
            update catalog_skus
            set public_price = 120.00, stock_quantity = 2.000, updated_at = now()
            where sku_code = 'CART-SKU-1'
            """);

        MvcResult changed = mvc.perform(
            get("/api/v1/cart").cookie(new Cookie("29harf_cart", guestToken))
        ).andExpect(status().isOk()).andReturn();
        JsonNode changedJson = json.readTree(changed.getResponse().getContentAsString());
        assertThat(changedJson.path("hasChanges").asBoolean()).isTrue();
        assertThat(changedJson.path("items").get(0).path("priceChanged").asBoolean()).isTrue();
        assertThat(changedJson.path("items").get(0).path("stockChanged").asBoolean()).isTrue();
        assertThat(changedJson.path("items").get(0).path("available").asBoolean()).isFalse();
        assertThat(changedJson.path("pricingError").asText()).contains("Yetersiz stok");

        mvc.perform(
            put("/api/v1/cart/items/CART-SKU-1")
                .cookie(new Cookie("29harf_cart", guestToken), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":21}")
        ).andExpect(status().isConflict());
    }

    @Test
    void guestToCustomerMergeIsDeterministicAndIdempotent() throws Exception {
        Session session = registerVerifyAndLogin("cart-user@example.test", "StrongPass-123");

        mvc.perform(
            post("/api/v1/cart/items")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"skuCode\":\"CART-SKU-1\",\"quantity\":1}")
        ).andExpect(status().isOk());

        MvcResult guestAdded = mvc.perform(
            post("/api/v1/cart/items")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"skuCode\":\"CART-SKU-1\",\"quantity\":2}")
        ).andExpect(status().isOk()).andReturn();
        String guestToken = cookieValue(guestAdded, "29harf_cart");

        MvcResult merged = mvc.perform(
            get("/api/v1/cart")
                .cookie(sessionCookie(session), new Cookie("29harf_cart", guestToken))
        ).andExpect(status().isOk()).andReturn();
        JsonNode mergedJson = json.readTree(merged.getResponse().getContentAsString());
        assertThat(mergedJson.path("ownerType").asText()).isEqualTo("CUSTOMER");
        assertThat(mergedJson.path("itemCount").asInt()).isEqualTo(3);
        assertThat(mergedJson.path("items").get(0).path("quantity").asInt()).isEqualTo(3);

        MvcResult mergedAgain = mvc.perform(
            get("/api/v1/cart")
                .cookie(sessionCookie(session), new Cookie("29harf_cart", guestToken))
        ).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(mergedAgain.getResponse().getContentAsString())
            .path("itemCount").asInt()).isEqualTo(3);

        assertThat(jdbc.queryForObject(
            "select count(*) from commerce_carts where status = 'MERGED'",
            Long.class
        )).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
            "select count(*) from commerce_cart_items ci join commerce_carts c on c.id = ci.cart_id where c.status = 'MERGED'",
            Long.class
        )).isZero();
    }


    @Test
    void concurrentTabsIncrementSameGuestCartWithoutLostUpdate() throws Exception {
        MvcResult added = mvc.perform(
            post("/api/v1/cart/items")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"skuCode\":\"CART-SKU-1\",\"quantity\":1}")
        ).andExpect(status().isOk()).andReturn();

        String guestHash = tokens.sha256(cookieValue(added, "29harf_cart"));
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);

        Future<?> first = pool.submit(() -> addAfter(start, guestHash));
        Future<?> second = pool.submit(() -> addAfter(start, guestHash));
        start.countDown();
        first.get();
        second.get();
        pool.shutdown();

        var cart = carts.get(null, guestHash);
        assertThat(cart.itemCount()).isEqualTo(3);
        assertThat(cart.items()).singleElement().satisfies(line ->
            assertThat(line.quantity()).isEqualTo(3)
        );
    }

    @Test
    void overflowingMergeKeepsBothCartsAndCookieUntilCustomerMakesRoom() throws Exception {
        Session session = registerVerifyAndLogin("capacity@example.test", "StrongPass-123");
        long accountId = jdbc.queryForObject("select id from customer_accounts where email = 'capacity@example.test'", Long.class);
        carts.get(accountId, null);
        long customerCart = jdbc.queryForObject("select id from commerce_carts where customer_account_id = ?", Long.class, accountId);
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key,
                unit, currency, vat_rate, public_price, stock_quantity, is_active)
            select p.id, 'CAP-' || n, 'CAP-' || n, 'cap-' || n, 'AD', 'TRY', 20, 1, 10, true
            from catalog_products p cross join generate_series(1, 100) n
            where p.slug = 'cart-product'
            """);
        jdbc.update("""
            insert into commerce_cart_items(cart_id, sku_id, quantity, observed_unit_price, observed_stock_quantity)
            select ?, id, 1, public_price, stock_quantity from catalog_skus where sku_code like 'CAP-%'
            """, customerCart);
        String rawGuest = tokens.randomToken();
        String guestHash = tokens.sha256(rawGuest);
        carts.add(null, guestHash, "CART-SKU-1", 1);

        for (int repeat = 0; repeat < 2; repeat++) {
            MvcResult pending = mvc.perform(get("/api/v1/cart")
                .cookie(sessionCookie(session), new Cookie("29harf_cart", rawGuest)))
                .andExpect(status().isOk()).andReturn();
            JsonNode view = json.readTree(pending.getResponse().getContentAsString());
            assertThat(view.path("mergePending").asBoolean()).isTrue();
            assertThat(view.path("items").size()).isEqualTo(100);
            assertThat(view.path("quote").isNull()).isFalse();
            assertThat(pending.getResponse().getHeaders("Set-Cookie")).isEmpty();
            assertThat(carts.get(null, guestHash).itemCount()).isEqualTo(1);
        }
        MvcResult explicit = mvc.perform(post("/api/v1/cart/merge")
            .cookie(sessionCookie(session), new Cookie("29harf_cart", rawGuest), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()))
            .andExpect(status().isOk()).andReturn();
        assertThat(explicit.getResponse().getHeaders("Set-Cookie")).isEmpty();
        carts.remove(accountId, guestHash, "CAP-1");
        MvcResult merged = mvc.perform(get("/api/v1/cart")
            .cookie(sessionCookie(session), new Cookie("29harf_cart", rawGuest)))
            .andExpect(status().isOk()).andReturn();
        JsonNode view = json.readTree(merged.getResponse().getContentAsString());
        assertThat(view.path("mergePending").asBoolean()).isFalse();
        assertThat(view.path("items").size()).isEqualTo(100);
        assertThat(carts.hasOpenGuest(guestHash)).isFalse();
        assertThat(carts.get(accountId, guestHash).itemCount()).isEqualTo(100);
    }

    private Session registerVerifyAndLogin(String email, String password) throws Exception {
        MvcResult registered = mvc.perform(
            post("/api/v1/account/register")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isCreated()).andReturn();

        String verification = json.readTree(registered.getResponse().getContentAsString())
            .path("testVerificationToken").asText();

        mvc.perform(
            post("/api/v1/account/verify-email")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TokenPayload(verification)))
        ).andExpect(status().isOk());

        MvcResult login = mvc.perform(
            post("/api/v1/account/login")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isOk()).andReturn();

        return new Session(cookieValue(login, "29harf_session"));
    }


    private void addAfter(CountDownLatch start, String guestHash) {
        try {
            start.await();
            carts.add(null, guestHash, "CART-SKU-1", 1);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(interrupted);
        }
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

    private Cookie sessionCookie(Session session) {
        return new Cookie("29harf_session", session.token());
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, csrfToken());
    }

    private String csrfToken() {
        return "n11-fixed-csrf-token-for-cart-integration";
    }

    private void seedProduct() {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('cart-brand', 'Cart Brand', 'ERP-CART-BRAND')
            returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('cart-category', 'Cart Category', 1, true)
            returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision
            )
            values (
                'ERP-CART-P-1', 'cart-product', ?, 'Cart Product', 'Cart integration test',
                true, 'PUBLISHED', now() - interval '1 minute', 1
            )
            returning id
            """, Long.class, brand);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, product, category);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (?, 'ERP-CART-SKU-1', 'CART-SKU-1', 'default', '8690000011001',
                    'AD', 'TRY', 20.00, 100.00, 10.000, true, 1)
            """, product);
    }

    private record Credentials(String email, String password) {}
    private record TokenPayload(String token) {}
    private record Session(String token) {}
}
