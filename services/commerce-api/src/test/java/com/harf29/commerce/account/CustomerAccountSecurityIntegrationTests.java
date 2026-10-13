package com.harf29.commerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CustomerAccountSecurityIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void accountProperties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("account.login-max-attempts", () -> "3");
        registry.add("account.login-email-max-attempts", () -> "5");
        registry.add("account.register-max-attempts", () -> "10");
        registry.add("account.reset-max-attempts", () -> "10");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountRateLimitService rateLimits;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    @BeforeEach
    void clean() {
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
    void twoUsersAreIsolatedCsrfIsRequiredAndLogoutRevokesSession() throws Exception {
        Session alice = registerVerifyAndLogin("alice@example.test", "StrongPass-123");
        Session bob = registerVerifyAndLogin("bob@example.test", "StrongPass-456");

        MvcResult created = mvc.perform(
            post("/api/v1/account/addresses")
                .cookie(sessionCookie(alice), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "label":"Ev",
                      "recipientName":"Alice Test",
                      "phone":"+90 555 000 0001",
                      "addressLine1":"Test Mahallesi 1",
                      "district":"Konak",
                      "city":"İzmir",
                      "postalCode":"35000",
                      "defaultShipping":true,
                      "defaultBilling":true
                    }
                    """)
        ).andExpect(status().isCreated()).andReturn();

        long addressId = json.readTree(created.getResponse().getContentAsString()).path("id").asLong();

        mvc.perform(get("/api/v1/account/addresses/" + addressId).cookie(sessionCookie(bob)))
            .andExpect(status().isNotFound());

        mvc.perform(
            put("/api/v1/account/addresses/" + addressId)
                .cookie(sessionCookie(bob), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "label":"Başkasının adresi",
                      "recipientName":"Bob Test",
                      "phone":"+90 555 000 0002",
                      "addressLine1":"Başka adres",
                      "district":"Bornova",
                      "city":"İzmir",
                      "defaultShipping":false,
                      "defaultBilling":false
                    }
                    """)
        ).andExpect(status().isNotFound());

        mvc.perform(
            put("/api/v1/account/favorites/n09-test-urun")
                .cookie(sessionCookie(alice), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
        ).andExpect(status().isNoContent());

        String bobFavorites = mvc.perform(
            get("/api/v1/account/favorites").cookie(sessionCookie(bob))
        ).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(bobFavorites).size()).isZero();

        mvc.perform(
            post("/api/v1/account/addresses")
                .cookie(sessionCookie(alice))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "label":"CSRF",
                      "recipientName":"Alice",
                      "phone":"+90 555 000 0001",
                      "addressLine1":"Engellenmeli",
                      "district":"Konak",
                      "city":"İzmir",
                      "defaultShipping":false,
                      "defaultBilling":false
                    }
                    """)
        ).andExpect(status().isForbidden());

        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(alice)))
            .andExpect(status().isOk());

        mvc.perform(
            post("/api/v1/account/logout")
                .cookie(sessionCookie(alice), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
        ).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(alice)))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void verificationCanBeResentAndOldTokenIsInvalidated() throws Exception {
        String email = "resend@example.test";
        String password = "StrongPass-789";

        MvcResult registered = mvc.perform(
            post("/api/v1/account/register")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isCreated()).andReturn();

        String originalToken = json.readTree(registered.getResponse().getContentAsString())
            .path("testVerificationToken").asText();
        assertThat(originalToken).isNotBlank();

        mvc.perform(
            post("/api/v1/account/verification/resend")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new EmailPayload(email)))
        ).andExpect(status().isForbidden());

        MvcResult resent = mvc.perform(
            post("/api/v1/account/verification/resend")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new EmailPayload(email)))
        ).andExpect(status().isOk()).andReturn();

        String replacementToken = json.readTree(resent.getResponse().getContentAsString())
            .path("testVerificationToken").asText();
        assertThat(replacementToken).isNotBlank().isNotEqualTo(originalToken);

        mvc.perform(
            post("/api/v1/account/verify-email")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TokenPayload(originalToken)))
        ).andExpect(status().isBadRequest());

        mvc.perform(
            post("/api/v1/account/verify-email")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TokenPayload(replacementToken)))
        ).andExpect(status().isOk());

        assertThat(login(email, password).token()).isNotBlank();
    }

    @Test
    void resetTokenIsSingleUseAndExpiringAndLoginIsRateLimited() throws Exception {
        Session session = registerVerifyAndLogin("reset@example.test", "StrongPass-123");

        String resetToken = requestReset("reset@example.test");

        mvc.perform(
            post("/api/v1/account/password/reset/confirm")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new ResetPayload(resetToken, "NewStrongPass-987")))
        ).andExpect(status().isNoContent());

        mvc.perform(
            post("/api/v1/account/password/reset/confirm")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new ResetPayload(resetToken, "AnotherStrong-987")))
        ).andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(session)))
            .andExpect(status().isUnauthorized());

        Session newSession = login("reset@example.test", "NewStrongPass-987");
        String expiringToken = requestReset("reset@example.test");
        jdbc.update("""
            update customer_account_tokens
            set expires_at = now() - interval '1 minute'
            where token_hash = ?
            """,
            new TokenCodec().sha256(expiringToken)
        );

        mvc.perform(
            post("/api/v1/account/password/reset/confirm")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new ResetPayload(expiringToken, "ExpiredPass-123")))
        ).andExpect(status().isBadRequest());

        assertThat(newSession.token()).isNotBlank();

        for (int attempt = 1; attempt <= 3; attempt++) {
            mvc.perform(
                post("/api/v1/account/login")
                    .cookie(csrfCookie())
                    .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"email":"rate-limit@example.test","password":"WrongPassword-123"}
                        """)
            ).andExpect(status().isUnauthorized());
        }

        mvc.perform(
            post("/api/v1/account/login")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"email":"rate-limit@example.test","password":"WrongPassword-123"}
                    """)
        ).andExpect(status().isTooManyRequests());
    }

    private org.springframework.test.web.servlet.ResultActions failedLoginFrom(String remote, String forwarded) throws Exception {
        var request = post("/api/v1/account/login")
            .cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"email":"spoof@example.test","password":"WrongPassword-123"}
                """)
            .with(r -> { r.setRemoteAddr(remote); return r; });
        if (forwarded != null) request.header("X-Forwarded-For", forwarded);
        return mvc.perform(request);
    }

    @Test
    void spoofedForwardedForFromUntrustedPeerDoesNotBypassLoginLimit() throws Exception {
        for (int attempt = 1; attempt <= 3; attempt++) {
            failedLoginFrom("203.0.113.9", "198.51.100." + attempt).andExpect(status().isUnauthorized());
        }
        failedLoginFrom("203.0.113.9", "198.51.100.200").andExpect(status().isTooManyRequests());
    }

    @Test
    void perEmailBucketBlocksRotatingClientAddresses() throws Exception {
        for (int attempt = 1; attempt <= 5; attempt++) {
            failedLoginFrom("203.0.113." + attempt, null).andExpect(status().isUnauthorized());
        }
        failedLoginFrom("203.0.113.100", null).andExpect(status().isTooManyRequests());
    }

    @Test
    void csrfRefreshReusesCookieSoOtherTabsRemainValid() throws Exception {
        MvcResult first = mvc.perform(get("/api/v1/account/csrf"))
            .andExpect(status().isOk()).andReturn();
        String token = json.readTree(first.getResponse().getContentAsString()).path("token").asText();
        MvcResult second = mvc.perform(get("/api/v1/account/csrf")
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, token)))
            .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(second.getResponse().getContentAsString()).path("token").asText())
            .isEqualTo(token);
        mvc.perform(post("/api/v1/account/password/reset/request")
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, token))
            .header(AccountCsrfFilter.HEADER_NAME, token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"missing@example.test\"}"))
            .andExpect(status().isOk());
    }

    @Test
    void attemptAndBlockSurviveCallerRollbackAndWindowRollover() {
        var outer = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> outer.executeWithoutResult(status -> {
            rateLimits.consume("regression", "subject", 1);
            throw new IllegalArgumentException("business validation failed");
        })).isInstanceOf(IllegalArgumentException.class);
        String key = new TokenCodec().sha256("regression:subject");
        assertThat(jdbc.queryForObject("select attempts from customer_auth_rate_limits where scope_key = ?",
            Integer.class, key)).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> rateLimits.consume("regression", "subject", 1))
            .isInstanceOf(AccountRateLimitException.class);
        assertThat(jdbc.queryForObject("select blocked_until > now() from customer_auth_rate_limits where scope_key = ?",
            Boolean.class, key)).isTrue();
        jdbc.update("update customer_auth_rate_limits set window_started_at = now() - interval '1 hour' where scope_key = ?", key);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> rateLimits.consume("regression", "subject", 1))
            .isInstanceOf(AccountRateLimitException.class);
        jdbc.update("update customer_auth_rate_limits set blocked_until = now() - interval '1 second' where scope_key = ?", key);
        rateLimits.consume("regression", "subject", 1);
        assertThat(jdbc.queryForObject("select attempts from customer_auth_rate_limits where scope_key = ?",
            Integer.class, key)).isEqualTo(1);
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
        assertThat(verification).isNotBlank();

        mvc.perform(
            post("/api/v1/account/verify-email")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TokenPayload(verification)))
        ).andExpect(status().isOk());

        return login(email, password);
    }

    private Session login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(
            post("/api/v1/account/login")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isOk()).andReturn();

        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).startsWith("29harf_session=");
        String token = setCookie.substring("29harf_session=".length(), setCookie.indexOf(';'));
        return new Session(token);
    }

    private String requestReset(String email) throws Exception {
        MvcResult result = mvc.perform(
            post("/api/v1/account/password/reset/request")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new EmailPayload(email)))
        ).andExpect(status().isOk()).andReturn();
        String token = json.readTree(result.getResponse().getContentAsString())
            .path("testResetToken").asText();
        assertThat(token).isNotBlank();
        return token;
    }

    private Cookie sessionCookie(Session session) {
        return new Cookie("29harf_session", session.token());
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, csrfToken());
    }

    private String csrfToken() {
        return "n09-fixed-csrf-token-for-integration-test";
    }

    private void seedPublicProduct() {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('n09-brand', 'N09 Brand', 'ERP-N09-BRAND')
            returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('n09-kategori', 'N09 Kategori', 1, true)
            returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision
            )
            values (
                'ERP-N09-P-1', 'n09-test-urun', ?, 'N09 Test Ürün', 'Favori testi',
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
            values (?, 'ERP-N09-SKU-1', 'N09-SKU-1', 'default', '8690000009001',
                    'AD', 'TRY', 20.00, 99.90, 5.000, true, 1)
            """, product);
    }

    private record Credentials(String email, String password) {}
    private record TokenPayload(String token) {}
    private record EmailPayload(String email) {}
    private record ResetPayload(String token, String newPassword) {}
    private record Session(String token) {}
}
