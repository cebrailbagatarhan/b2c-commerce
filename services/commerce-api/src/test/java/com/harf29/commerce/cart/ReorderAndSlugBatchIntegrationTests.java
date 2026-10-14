package com.harf29.commerce.cart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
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
class ReorderAndSlugBatchIntegrationTests {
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

    @BeforeEach
    void clean() {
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
    }

    @Test
    void slugBatchReturnsOnlyPublishedSellableProductsInRequestOrderWithoutInternalFields() throws Exception {
        long category = category();
        product(category, "rv-live-a", "RV-A", "100.00", "5", "PUBLISHED", "now() - interval '1 minute'", true);
        product(category, "rv-live-b", "RV-B", "55.50", "0", "PUBLISHED", "now() - interval '1 minute'", true);
        product(category, "rv-draft", "RV-D", "10.00", "5", "DRAFT", "null", true);
        product(category, "rv-future", "RV-F", "10.00", "5", "PUBLISHED", "now() + interval '1 day'", true);
        product(category, "rv-inactive", "RV-I", "10.00", "5", "PUBLISHED", "now() - interval '1 minute'", false);

        MvcResult result = mvc.perform(get("/api/v1/catalog/products")
            .param("slugs", "rv-live-b,rv-draft,rv-missing,rv-future,rv-inactive,rv-live-a,rv-live-b"))
            .andExpect(status().isOk()).andReturn();

        assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        List<String> slugs = new ArrayList<>();
        body.path("items").forEach(item -> slugs.add(item.path("slug").asText()));
        assertThat(slugs).containsExactly("rv-live-b", "rv-live-a");
        assertThat(body.path("items").get(1).path("publicPrice").decimalValue()).isEqualByComparingTo("100.00");

        TreeSet<String> fields = new TreeSet<>();
        body.path("items").get(0).propertyNames().forEach(fields::add);
        assertThat(fields).containsExactlyInAnyOrder(
            "slug", "categorySlug", "brand", "name", "description",
            "publicPrice", "currency", "imageUrl", "imageAlt"
        );
    }

    @Test
    void slugBatchIsCappedAtTwentyFourAndRejectsMalformedSlugs() throws Exception {
        long category = category();
        List<String> requested = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            String slug = "rv-bulk-" + i;
            product(category, slug, "RV-BULK-" + i, "10.00", "5", "PUBLISHED", "now() - interval '1 minute'", true);
            requested.add(slug);
        }
        MvcResult capped = mvc.perform(get("/api/v1/catalog/products").param("slugs", String.join(",", requested)))
            .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(capped.getResponse().getContentAsString()).path("items").size()).isEqualTo(24);

        mvc.perform(get("/api/v1/catalog/products").param("slugs", "ok-slug,Bad Slug!"))
            .andExpect(status().isBadRequest());
        MvcResult empty = mvc.perform(get("/api/v1/catalog/products").param("slugs", ""))
            .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(empty.getResponse().getContentAsString()).path("items").size()).isZero();
    }

    @Test
    void shippingInfoExposesConfiguredRuleAndNoDispatchPromiseByDefault() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/pricing/shipping-info"))
            .andExpect(status().isOk()).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        assertThat(body.path("currency").asText()).isEqualTo("TRY");
        assertThat(body.path("shippingGross").decimalValue()).isEqualByComparingTo("79.90");
        assertThat(body.path("freeShippingThreshold").decimalValue()).isEqualByComparingTo("1500.00");
        assertThat(body.path("dispatchMinBusinessDays").isNull()).isTrue();
        assertThat(body.path("dispatchMaxBusinessDays").isNull()).isTrue();
    }

    @Test
    void reorderUsesCurrentPriceAndStockAndReportsAddedReducedAndSkippedLines() throws Exception {
        long category = category();
        long a = product(category, "ro-a", "RO-A", "100.00", "10", "PUBLISHED", "now() - interval '1 minute'", true);
        long b = product(category, "ro-b", "RO-B", "40.00", "10", "PUBLISHED", "now() - interval '1 minute'", true);
        long c = product(category, "ro-c", "RO-C", "30.00", "10", "PUBLISHED", "now() - interval '1 minute'", true);
        long d = product(category, "ro-d", "RO-D", "20.00", "10", "PUBLISHED", "now() - interval '1 minute'", true);

        Session alice = registerAndLogin("alice-reorder@example.test");
        long aliceId = accountId("alice-reorder@example.test");
        order(aliceId, "ord_reorder_alice", List.of(
            new OrderLine(a, "RO-A", "ro-a", "Product ro-a", 3, "50.00"),
            new OrderLine(b, "RO-B", "ro-b", "Product ro-b", 5, "40.00"),
            new OrderLine(c, "RO-C", "ro-c", "Product ro-c", 1, "30.00"),
            new OrderLine(d, "RO-D", "ro-d", "Product ro-d", 1, "20.00")
        ));

        jdbc.update("update catalog_skus set public_price = 120.00 where sku_code = 'RO-A'");
        jdbc.update("update catalog_skus set stock_quantity = 2.000 where sku_code = 'RO-B'");
        jdbc.update("update catalog_products set publication_status = 'DRAFT' where slug = 'ro-c'");
        jdbc.update("update catalog_skus set stock_quantity = 0 where sku_code = 'RO-D'");

        MvcResult result = mvc.perform(post("/api/v1/cart/reorder/ord_reorder_alice")
            .cookie(sessionCookie(alice), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()))
            .andExpect(status().isOk()).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString());

        assertThat(body.path("added")).hasSize(1);
        assertThat(body.path("added").get(0).path("skuCode").asText()).isEqualTo("RO-A");
        assertThat(body.path("added").get(0).path("quantity").asInt()).isEqualTo(3);

        assertThat(body.path("reduced")).hasSize(1);
        assertThat(body.path("reduced").get(0).path("skuCode").asText()).isEqualTo("RO-B");
        assertThat(body.path("reduced").get(0).path("requested").asInt()).isEqualTo(5);
        assertThat(body.path("reduced").get(0).path("quantity").asInt()).isEqualTo(2);
        assertThat(body.path("reduced").get(0).path("reason").asText()).isEqualTo("STOCK_LIMITED");

        assertThat(body.path("skipped")).hasSize(2);
        assertThat(body.path("skipped").get(0).path("skuCode").asText()).isEqualTo("RO-C");
        assertThat(body.path("skipped").get(0).path("reason").asText()).isEqualTo("UNAVAILABLE");
        assertThat(body.path("skipped").get(1).path("skuCode").asText()).isEqualTo("RO-D");
        assertThat(body.path("skipped").get(1).path("reason").asText()).isEqualTo("OUT_OF_STOCK");

        JsonNode cart = body.path("cart");
        assertThat(cart.path("itemCount").asInt()).isEqualTo(5);
        JsonNode lineA = null;
        for (JsonNode line : cart.path("items")) {
            if ("RO-A".equals(line.path("skuCode").asText())) lineA = line;
        }
        assertThat(lineA).isNotNull();
        // The order snapshot said 50.00; the cart must carry today's price, not the snapshot.
        assertThat(lineA.path("currentUnitPrice").decimalValue()).isEqualByComparingTo("120.00");
        assertThat(lineA.path("observedUnitPrice").decimalValue()).isEqualByComparingTo("120.00");
        assertThat(lineA.path("priceChanged").asBoolean()).isFalse();
        BigDecimal unitInQuote = cart.path("quote").path("lines").get(0).path("unitGross").decimalValue();
        assertThat(unitInQuote).isEqualByComparingTo("120.00");
    }

    @Test
    void reorderRespectsExistingCartQuantityAndStockOnSecondCall() throws Exception {
        long category = category();
        long a = product(category, "ro2-a", "RO2-A", "100.00", "4", "PUBLISHED", "now() - interval '1 minute'", true);
        Session alice = registerAndLogin("alice-reorder2@example.test");
        order(accountId("alice-reorder2@example.test"), "ord_reorder_twice", List.of(
            new OrderLine(a, "RO2-A", "ro2-a", "Product ro2-a", 3, "100.00")
        ));

        for (int round = 0; round < 2; round++) {
            mvc.perform(post("/api/v1/cart/reorder/ord_reorder_twice")
                .cookie(sessionCookie(alice), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken()))
                .andExpect(status().isOk());
        }
        Integer quantity = jdbc.queryForObject("""
            select ci.quantity from commerce_cart_items ci join catalog_skus s on s.id = ci.sku_id
            where s.sku_code = 'RO2-A'
            """, Integer.class);
        assertThat(quantity).isEqualTo(4);
    }

    @Test
    void reorderEnforcesOwnershipSessionAndCsrf() throws Exception {
        long category = category();
        long a = product(category, "ro3-a", "RO3-A", "100.00", "10", "PUBLISHED", "now() - interval '1 minute'", true);
        Session alice = registerAndLogin("alice-reorder3@example.test");
        Session bob = registerAndLogin("bob-reorder3@example.test");
        order(accountId("alice-reorder3@example.test"), "ord_reorder_private", List.of(
            new OrderLine(a, "RO3-A", "ro3-a", "Product ro3-a", 1, "100.00")
        ));

        mvc.perform(post("/api/v1/cart/reorder/ord_reorder_private")
            .cookie(sessionCookie(bob), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()))
            .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/cart/reorder/ord_reorder_private")
            .cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/cart/reorder/ord_reorder_private").cookie(sessionCookie(alice)))
            .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from commerce_cart_items", Long.class)).isZero();

        mvc.perform(post("/api/v1/cart/reorder/ord_reorder_private")
            .cookie(sessionCookie(alice), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()))
            .andExpect(status().isOk());
    }

    private Session registerAndLogin(String email) throws Exception {
        String password = "StrongPass-123";
        MvcResult registered = mvc.perform(post("/api/v1/account/register")
            .cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new Credentials(email, password))))
            .andExpect(status().isCreated()).andReturn();
        String verification = json.readTree(registered.getResponse().getContentAsString())
            .path("testVerificationToken").asText();
        mvc.perform(post("/api/v1/account/verify-email")
            .cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new TokenPayload(verification))))
            .andExpect(status().isOk());
        MvcResult login = mvc.perform(post("/api/v1/account/login")
            .cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new Credentials(email, password))))
            .andExpect(status().isOk()).andReturn();
        String setCookie = login.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_session=") + "29harf_session=".length();
        int end = setCookie.indexOf(';', start);
        return new Session(end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }

    private long accountId(String email) {
        return jdbc.queryForObject("select id from customer_accounts where email = ?", Long.class, email);
    }

    private long category() {
        return jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('rv-category', 'RV Category', 1, true) returning id
            """, Long.class);
    }

    private long product(long category, String slug, String sku, String price, String stock,
                         String status, String publishedAt, boolean active) {
        Long product = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description,
                is_active, publication_status, published_at, source_revision)
            values (?, ?, ?, 'integration test', ?, ?, %s, 1)
            returning id
            """.formatted(publishedAt), Long.class, "ERP-" + slug, slug, "Product " + slug, active, status);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, product, category);
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, 'default', 'AD', 'TRY', 20.00, ?, ?, true, 1)
            returning id
            """, Long.class, product, "ERP-" + sku, sku, new BigDecimal(price), new BigDecimal(stock));
    }

    private void order(long accountId, String orderKey, List<OrderLine> lines) {
        Long cartId = jdbc.query(
            "select id from commerce_carts where customer_account_id = ? and status = 'OPEN'",
            (rs, row) -> rs.getLong("id"), accountId).stream().findFirst()
            .orElseGet(() -> jdbc.queryForObject(
                "insert into commerce_carts(customer_account_id, status) values (?, 'OPEN') returning id",
                Long.class, accountId));
        Long checkoutId = jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, shipping_method, terms_version,
                terms_accepted_at, quote_fingerprint, quoted_grand_total, step, expires_at, closed_at)
            values (?, ?, 'STANDARD', 'terms-test', now(), repeat('a', 64), 100, 'PAYMENT',
                now() + interval '1 day', now())
            returning id
            """, Long.class, accountId, cartId);
        Long orderId = jdbc.queryForObject("""
            insert into commerce_orders(order_key, account_id, checkout_draft_id, idempotency_key,
                status, currency, merchandise_gross, discount, shipping_gross, net_total, vat_total,
                grand_total, shipping_method, shipping_address_snapshot, billing_address_snapshot,
                terms_version, terms_accepted_at, quote_fingerprint, reservation_expires_at, paid_at)
            values (?, ?, ?, ?, 'PAID', 'TRY', 100, 0, 0, 100, 0, 100, 'STANDARD',
                '{}'::jsonb, '{}'::jsonb, 'terms-test', now(), repeat('b', 64),
                now() + interval '15 minutes', now())
            returning id
            """, Long.class, orderKey, accountId, checkoutId, "idem-" + orderKey);
        int lineNo = 1;
        for (OrderLine line : lines) {
            BigDecimal unit = new BigDecimal(line.unitGross());
            BigDecimal gross = unit.multiply(BigDecimal.valueOf(line.quantity()));
            jdbc.update("""
                insert into commerce_order_lines(order_id, line_no, sku_id, sku_code, product_slug,
                    product_name, quantity, unit_gross, vat_rate, original_gross, discount, net, vat, gross)
                values (?, ?, ?, ?, ?, ?, ?, ?, 20, ?, 0, ?, 0, ?)
                """, orderId, lineNo++, line.skuId(), line.skuCode(), line.slug(), line.name(),
                BigDecimal.valueOf(line.quantity()), unit, gross, gross, gross);
        }
    }

    private Cookie sessionCookie(Session session) {
        return new Cookie("29harf_session", session.token());
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, csrfToken());
    }

    private String csrfToken() {
        return "n11-fixed-csrf-token-for-reorder-integration";
    }

    private record Credentials(String email, String password) {}
    private record TokenPayload(String token) {}
    private record Session(String token) {}
    private record OrderLine(long skuId, String skuCode, String slug, String name, int quantity, String unitGross) {}
}
