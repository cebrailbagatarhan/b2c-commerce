package com.harf29.commerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AccountSecurityPrivacyIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("account.login-max-attempts", () -> "50");
        registry.add("account.login-email-max-attempts", () -> "50");
        registry.add("account.register-max-attempts", () -> "50");
        registry.add("account.password-change-max-attempts", () -> "3");
        registry.add("account.export-max-attempts", () -> "2");
        registry.add("account.coupon-failure-max-attempts", () -> "3");
    }

    private static final String CSRF = "n09-fixed-csrf-token-for-integration-test";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("delete from return_request_events");
        jdbc.update("delete from return_request_lines");
        jdbc.update("delete from return_requests");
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
        seedPublicProduct();
    }

    @Test
    void wrongCurrentPasswordIsRejectedAndRateLimited() throws Exception {
        registerAndVerify("pw@example.test", "StrongPass-123");
        String session = login("pw@example.test", "StrongPass-123");

        for (int i = 0; i < 3; i++) {
            mvc.perform(csrf(post("/api/v1/account/password/change"), session)
                .content("{\"currentPassword\":\"wrong-password-1\",\"newPassword\":\"NewStrongPass-456\"}"))
                .andExpect(status().isForbidden());
        }
        MvcResult limited = mvc.perform(csrf(post("/api/v1/account/password/change"), session)
            .content("{\"currentPassword\":\"StrongPass-123\",\"newPassword\":\"NewStrongPass-456\"}"))
            .andExpect(status().isTooManyRequests()).andReturn();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();
        // The password was not changed.
        login("pw@example.test", "StrongPass-123");
    }

    @Test
    void changingPasswordRevokesOtherSessionsKeepsCurrentAndNotifies() throws Exception {
        registerAndVerify("keep@example.test", "StrongPass-123");
        String current = login("keep@example.test", "StrongPass-123");
        String other = login("keep@example.test", "StrongPass-123");
        long keepId = jdbc.queryForObject("select id from customer_accounts where email = 'keep@example.test'", Long.class);
        jdbc.update("""
            insert into customer_account_tokens(account_id, purpose, token_hash, expires_at)
            values (?, 'PASSWORD_RESET', repeat('d', 64), now() + interval '1 hour')
            """, keepId);

        mvc.perform(csrf(post("/api/v1/account/password/change"), current)
            .content("{\"currentPassword\":\"StrongPass-123\",\"newPassword\":\"NewStrongPass-456\"}"))
            .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(current))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(other))).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_account_tokens where account_id = ? and purpose = 'PASSWORD_RESET' and consumed_at is null",
            Long.class, keepId)).isZero();
        assertThat(jdbc.queryForObject(
            "select count(*) from notification_outbox where template_key = 'PASSWORD_CHANGED'", Long.class
        )).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_access_events where event_type = 'PASSWORD_CHANGED'", Long.class
        )).isEqualTo(1L);

        mvc.perform(post("/api/v1/account/login").cookie(csrfCookie()).header("X-CSRF-Token", CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"keep@example.test\",\"password\":\"StrongPass-123\"}"))
            .andExpect(status().isUnauthorized());
        login("keep@example.test", "NewStrongPass-456");
    }

    @Test
    void profileUsesOptimisticVersion() throws Exception {
        registerAndVerify("profile@example.test", "StrongPass-123");
        String session = login("profile@example.test", "StrongPass-123");
        JsonNode me = json.readTree(mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(session)))
            .andReturn().getResponse().getContentAsString());
        int version = me.path("version").asInt();

        String body = "{\"fullName\":\"Ayşe Yılmaz\",\"phone\":\"0555 000 00 01\",\"version\":" + version + "}";
        JsonNode updated = json.readTree(mvc.perform(csrf(put("/api/v1/account/profile"), session).content(body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(updated.path("fullName").asText()).isEqualTo("Ayşe Yılmaz");
        assertThat(updated.path("phone").asText()).isEqualTo("+905550000001");
        assertThat(updated.path("version").asInt()).isEqualTo(version + 1);

        mvc.perform(csrf(put("/api/v1/account/profile"), session).content(body))
            .andExpect(status().isConflict());
        mvc.perform(csrf(put("/api/v1/account/profile"), session)
            .content("{\"fullName\":\"X\",\"phone\":\"123\",\"version\":" + (version + 1) + "}"))
            .andExpect(status().isBadRequest());
    }

    @Test
    void sessionsAreOwnedByTheirAccount() throws Exception {
        registerAndVerify("alice@example.test", "StrongPass-123");
        registerAndVerify("bob@example.test", "StrongPass-456");
        String aliceMain = login("alice@example.test", "StrongPass-123");
        String aliceOther = login("alice@example.test", "StrongPass-123");
        String bob = login("bob@example.test", "StrongPass-456");

        JsonNode list = json.readTree(mvc.perform(get("/api/v1/account/sessions").cookie(sessionCookie(aliceMain)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(list.size()).isEqualTo(2);
        long currentCount = list.findValues("current").stream().filter(JsonNode::asBoolean).count();
        assertThat(currentCount).isEqualTo(1);
        assertThat(list.toString()).doesNotContain("tokenHash").doesNotContain("token_hash");
        // Only a fixed, coarse field set is exposed: no token, no IP, no raw User-Agent.
        java.util.Set<String> fields = new java.util.TreeSet<>();
        fields.addAll(list.get(0).propertyNames());
        assertThat(fields).containsExactly("createdAt", "current", "device", "expiresAt", "id", "lastSeenAt");

        long bobSessionId = jdbc.queryForObject(
            "select s.id from customer_sessions s join customer_accounts a on a.id = s.account_id "
                + "where a.email = 'bob@example.test'", Long.class);
        mvc.perform(csrf(delete("/api/v1/account/sessions/" + bobSessionId), aliceMain))
            .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(bob))).andExpect(status().isOk());

        long otherId = 0;
        for (JsonNode row : list) if (!row.path("current").asBoolean()) otherId = row.path("id").asLong();
        mvc.perform(csrf(delete("/api/v1/account/sessions/" + otherId), aliceMain))
            .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(aliceOther))).andExpect(status().isUnauthorized());

        String third = login("alice@example.test", "StrongPass-123");
        JsonNode revoked = json.readTree(mvc.perform(csrf(post("/api/v1/account/sessions/revoke-others"), aliceMain))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(revoked.path("revoked").asInt()).isEqualTo(1);
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(third))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(aliceMain))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(bob))).andExpect(status().isOk());
    }

    @Test
    void exportContainsOnlyOwnDataAndNoSecretsAndIsRateLimited() throws Exception {
        long alice = registerAndVerify("exp-a@example.test", "StrongPass-123");
        long bob = registerAndVerify("exp-b@example.test", "StrongPass-456");
        String session = login("exp-a@example.test", "StrongPass-123");
        login("exp-b@example.test", "StrongPass-456");
        address(alice, "Alice Adres");
        address(bob, "Bob Gizli Adres");
        favorite(alice);
        order(alice, "ord_exp_alice", "PAID", "DELIVERED", "100.00");
        order(bob, "ord_exp_bob", "PAID", "DELIVERED", "200.00");

        MvcResult result = mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(session)))
            .andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getHeader("Content-Disposition")).contains("attachment");
        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("exp-a@example.test", "Alice Adres", "ord_exp_alice", "n09-test-urun");
        assertThat(body).contains("Snapshot Alıcı", "Alice Fatura A.Ş.", "checkoutDrafts");
        assertThat(body).doesNotContain("exp-b@example.test", "Bob Gizli Adres", "ord_exp_bob")
            .doesNotContain("Bob Fatura A.Ş.")
            .doesNotContain("password").doesNotContain("$2a$").doesNotContain("token_hash")
            .doesNotContain("tokenHash").doesNotContain("internal");

        mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(session))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(session)))
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void deletionIsBlockedByOpenOrdersThenAnonymizesAndKeepsOrderSnapshots() throws Exception {
        long id = registerAndVerify("gone@example.test", "StrongPass-123");
        String session = login("gone@example.test", "StrongPass-123");
        String other = login("gone@example.test", "StrongPass-123");
        address(id, "Silinecek Adres");
        favorite(id);
        long orderId = order(id, "ord_gone_1", "PAID", "PREPARING", "150.00");

        mvc.perform(csrf(post("/api/v1/account/delete"), session).content("{\"password\":\"wrong-password-1\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(csrf(post("/api/v1/account/delete"), session).content("{\"password\":\"StrongPass-123\"}"))
            .andExpect(status().isConflict());
        assertThat(accountStatus(id)).isEqualTo("ACTIVE");

        jdbc.update("update commerce_orders set fulfilment_status = 'DELIVERED' where id = ?", orderId);
        long returnId = jdbc.queryForObject("""
            insert into return_requests(return_key, order_id, request_key, fingerprint, reason, status)
            values ('ret_gone_1', ?, 'req-1', repeat('c', 64), 'OTHER', 'SUBMITTED') returning id
            """, Long.class, orderId);
        mvc.perform(csrf(post("/api/v1/account/delete"), session).content("{\"password\":\"StrongPass-123\"}"))
            .andExpect(status().isConflict());
        jdbc.update("update return_requests set status = 'APPROVED' where id = ?", returnId);
        mvc.perform(csrf(post("/api/v1/account/delete"), session).content("{\"password\":\"StrongPass-123\"}"))
            .andExpect(status().isConflict());
        // RECEIVED is terminal (no refund flow yet), so it must not block erasure forever.
        jdbc.update("update return_requests set status = 'RECEIVED' where id = ?", returnId);

        MvcResult deleted = mvc.perform(csrf(post("/api/v1/account/delete"), session)
            .content("{\"password\":\"StrongPass-123\"}")).andExpect(status().isNoContent()).andReturn();
        assertThat(deleted.getResponse().getHeader("Set-Cookie")).contains("29harf_session=").contains("Max-Age=0");

        assertThat(accountStatus(id)).isEqualTo("DELETED");
        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, id))
            .endsWith("@deleted.invalid").doesNotContain("gone");
        assertThat(jdbc.queryForObject("select full_name is null and phone is null from customer_accounts where id = ?",
            Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from customer_addresses where account_id = ?", Long.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from customer_favorites where account_id = ?", Long.class, id)).isZero();
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_sessions where account_id = ? and revoked_at is null", Long.class, id)).isZero();
        assertThat(jdbc.queryForObject(
            "select shipping_address_snapshot->>'recipientName' from commerce_orders where id = ?", String.class, orderId))
            .isEqualTo("Snapshot Alıcı");
        assertThat(jdbc.queryForObject("select grand_total from commerce_orders where id = ?", BigDecimal.class, orderId))
            .isEqualByComparingTo("150.00");
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(other))).andExpect(status().isUnauthorized());

        mvc.perform(post("/api/v1/account/login").cookie(csrfCookie()).header("X-CSRF-Token", CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"gone@example.test\",\"password\":\"StrongPass-123\"}"))
            .andExpect(status().isUnauthorized());

        long fresh = registerAndVerify("gone@example.test", "StrongPass-789");
        assertThat(fresh).isNotEqualTo(id);
        login("gone@example.test", "StrongPass-789");
        assertThat(jdbc.queryForObject("select count(*) from commerce_orders where account_id = ?", Long.class, fresh)).isZero();
    }

    @Test
    void invalidCouponAttemptsAreLimitedButNormalQuotesAreNot() throws Exception {
        String valid = "{\"lines\":[{\"skuCode\":\"N09-SKU-1\",\"quantity\":1}]}";
        for (int i = 0; i < 6; i++) {
            mvc.perform(post("/api/v1/pricing/quote").contentType(MediaType.APPLICATION_JSON).content(valid))
                .andExpect(status().isOk());
        }
        String guess = "{\"lines\":[{\"skuCode\":\"N09-SKU-1\",\"quantity\":1}],\"couponCode\":\"GUESS%d\"}";
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/v1/pricing/quote").contentType(MediaType.APPLICATION_JSON)
                .content(guess.formatted(i))).andExpect(status().isBadRequest());
        }
        MvcResult limited = mvc.perform(post("/api/v1/pricing/quote").contentType(MediaType.APPLICATION_JSON)
            .content(guess.formatted(99))).andExpect(status().isTooManyRequests()).andReturn();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();
        // While blocked, coupon attempts are refused without evaluation; couponless quotes still work.
        mvc.perform(post("/api/v1/pricing/quote").contentType(MediaType.APPLICATION_JSON)
            .content(guess.formatted(100))).andExpect(status().isTooManyRequests());
        mvc.perform(post("/api/v1/pricing/quote").contentType(MediaType.APPLICATION_JSON).content(valid))
            .andExpect(status().isOk());
    }

    private String accountStatus(long accountId) {
        return jdbc.queryForObject("select status from customer_accounts where id = ?", String.class, accountId);
    }

    private MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder, String session) {
        return builder.cookie(sessionCookie(session), csrfCookie())
            .header("X-CSRF-Token", CSRF)
            .contentType(MediaType.APPLICATION_JSON);
    }

    private Cookie sessionCookie(String token) {
        return new Cookie("29harf_session", token);
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private long registerAndVerify(String email, String password) throws Exception {
        MvcResult registered = mvc.perform(post("/api/v1/account/register")
            .cookie(csrfCookie()).header("X-CSRF-Token", CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        JsonNode node = json.readTree(registered.getResponse().getContentAsString());
        MvcResult verified = mvc.perform(post("/api/v1/account/verify-email")
            .cookie(csrfCookie()).header("X-CSRF-Token", CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"token\":\"" + node.path("testVerificationToken").asText() + "\"}"))
            .andExpect(status().isOk()).andReturn();
        return json.readTree(verified.getResponse().getContentAsString()).path("id").asLong();
    }

    private String login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/account/login")
            .cookie(csrfCookie()).header("X-CSRF-Token", CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0) Chrome/120.0 Safari/537.36")
            .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
            .andExpect(status().isOk()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        return setCookie.substring("29harf_session=".length(), setCookie.indexOf(';'));
    }

    private void address(long accountId, String label) {
        jdbc.update("""
            insert into customer_addresses(account_id, label, recipient_name, phone, address_line1, district, city)
            values (?, ?, 'Alıcı', '+905550000001', 'Test Mah. 1', 'Konak', 'İzmir')
            """, accountId, label);
    }

    private void favorite(long accountId) {
        jdbc.update("insert into customer_favorites(account_id, product_id) select ?, id from catalog_products", accountId);
    }

    @Test
    void couponGuessesOnCheckoutDeliveryShareTheSameBucketsAsQuote() throws Exception {
        registerAndVerify("shared@example.test", "StrongPass-123");
        String session = login("shared@example.test", "StrongPass-123");
        String guess = "{\"lines\":[{\"skuCode\":\"N09-SKU-1\",\"quantity\":1}],\"couponCode\":\"GUESS%d\"}";
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/v1/pricing/quote").cookie(sessionCookie(session))
                .contentType(MediaType.APPLICATION_JSON).content(guess.formatted(i))).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/v1/pricing/quote").cookie(sessionCookie(session))
            .contentType(MediaType.APPLICATION_JSON).content(guess.formatted(3))).andExpect(status().isTooManyRequests());
        // The same buckets are now blocked, so the checkout path is refused before evaluating the coupon.
        mvc.perform(csrf(put("/api/v1/checkout/delivery"), session)
            .content("{\"shippingMethod\":\"STANDARD\",\"couponCode\":\"GUESS9\"}"))
            .andExpect(status().isTooManyRequests());
    }

    private long order(long accountId, String orderKey, String status, String fulfilment, String total) {
        Long cartId = jdbc.queryForObject("""
            insert into commerce_carts(customer_account_id, status) values (?, 'ABANDONED') returning id
            """, Long.class, accountId);
        Long draftId = jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, shipping_method, terms_version, terms_accepted_at,
                quote_fingerprint, quoted_grand_total, step, expires_at, closed_at)
            values (?, ?, 'STANDARD', 'terms-v1', now(), repeat('a', 64), ?, 'PAYMENT', now() + interval '1 day', now())
            returning id
            """, Long.class, accountId, cartId, new BigDecimal(total));
        return jdbc.queryForObject("""
            insert into commerce_orders(
                order_key, account_id, checkout_draft_id, idempotency_key, status, fulfilment_status, currency,
                merchandise_gross, discount, shipping_gross, net_total, vat_total, grand_total, shipping_method,
                shipping_address_snapshot, billing_address_snapshot, billing_profile_snapshot, terms_version,
                terms_accepted_at, quote_fingerprint, reservation_expires_at, paid_at)
            values (?, ?, ?, ?, ?, ?, 'TRY', ?, 0, 0, ?, 0, ?, 'STANDARD',
                '{"recipientName":"Snapshot Alıcı"}'::jsonb, '{}'::jsonb,
                ('{"type":"BUSINESS","companyName":"' || ? || '"}')::jsonb, 'terms-v1', now(),
                repeat('b', 64), now() + interval '15 minutes', now())
            returning id
            """, Long.class, orderKey, accountId, draftId, "idem-" + orderKey, status, fulfilment,
            new BigDecimal(total), new BigDecimal(total), new BigDecimal(total),
            orderKey.contains("bob") ? "Bob Fatura A.Ş." : "Alice Fatura A.Ş.");
    }

    private void seedPublicProduct() {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('n09-brand', 'N09 Brand', 'ERP-N09-BRAND') returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('n09-kategori', 'N09 Kategori', 1, true) returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision)
            values ('ERP-N09-P-1', 'n09-test-urun', ?, 'N09 Test Ürün', 'Favori testi',
                true, 'PUBLISHED', now() - interval '1 minute', 1)
            returning id
            """, Long.class, brand);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, product, category);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, 'ERP-N09-SKU-1', 'N09-SKU-1', 'default', '8690000009001',
                    'AD', 'TRY', 20.00, 99.90, 5.000, true, 1)
            """, product);
    }
}
