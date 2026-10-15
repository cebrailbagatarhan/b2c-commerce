package com.harf29.commerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

/** Registration must not reveal existing addresses; aggregate per-address limits must hold. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AuthEnumerationAndAddressLimitIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    private static final String CSRF = "enum-fixed-csrf-token-for-integration-test";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "false");
        registry.add("account.expose-test-tokens", () -> "false");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("account.register-max-attempts", () -> "100");
        registry.add("account.ip-login-max-attempts", () -> "4");
        registry.add("account.ip-register-max-attempts", () -> "4");
        registry.add("account.ip-reset-max-attempts", () -> "3");
        registry.add("staff.ip-login-max-attempts", () -> "3");
        registry.add("staff.cookie-secure", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("delete from notification_outbox");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_accounts");
    }

    @Test
    void registeringAnExistingAddressLooksIdenticalAndMailsTheOwnerOncePerWindow() throws Exception {
        String email = "owner@example.com";
        MockHttpServletResponse fresh = register(email, "StrongPass-123", "203.0.113.10");
        assertThat(fresh.getStatus()).isEqualTo(201);
        assertThat(templates(email)).containsExactly("VERIFY_EMAIL");
        jdbc.update("update customer_accounts set email_verified_at = now() where normalized_email = ?", email);

        MockHttpServletResponse again = register(email, "AnotherPass-456", "203.0.113.11");
        assertThat(again.getStatus()).isEqualTo(201);
        assertThat(json.readTree(again.getContentAsString())).isEqualTo(json.readTree(fresh.getContentAsString()));
        assertThat(templates(email)).containsExactlyInAnyOrder("VERIFY_EMAIL", "ACCOUNT_EXISTS");

        // The notice carries a reset link and never touches the existing password.
        String payload = jdbc.queryForObject(
            "select payload::text from notification_outbox where template_key = 'ACCOUNT_EXISTS'", String.class);
        assertThat(json.readTree(payload).path("token").asText()).hasSizeGreaterThan(30);
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_account_tokens where purpose = 'PASSWORD_RESET'", Integer.class))
            .isEqualTo(1);

        // Hammering the same address from other clients cannot spam the mailbox.
        for (int i = 0; i < 5; i++) {
            assertThat(register(email, "AnotherPass-456", "203.0.113." + (20 + i)).getStatus()).isEqualTo(201);
        }
        assertThat(templates(email).stream().filter("ACCOUNT_EXISTS"::equals).count()).isEqualTo(1);
    }

    @Test
    void unverifiedOwnerGetsAFreshVerificationLinkInsteadOfAResetLink() throws Exception {
        String email = "pending@example.com";
        assertThat(register(email, "StrongPass-123", "203.0.113.30").getStatus()).isEqualTo(201);
        assertThat(register(email, "StrongPass-123", "203.0.113.31").getStatus()).isEqualTo(201);
        assertThat(templates(email)).containsExactly("VERIFY_EMAIL", "VERIFY_EMAIL");
    }

    @Test
    void registerLoginAndResetAreLimitedPerAddressAcrossDifferentEmails() throws Exception {
        String ip = "198.51.100.7";
        for (int i = 0; i < 4; i++) {
            assertThat(register("user" + i + "@example.com", "StrongPass-123", ip).getStatus()).isEqualTo(201);
        }
        MockHttpServletResponse blocked = register("user99@example.com", "StrongPass-123", ip);
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isNotBlank();
        // Another address is unaffected.
        assertThat(register("user100@example.com", "StrongPass-123", "198.51.100.8").getStatus()).isEqualTo(201);

        for (int i = 0; i < 4; i++) {
            assertThat(call("/api/v1/account/login",
                Map.of("email", "x" + i + "@example.com", "password", "Wrong-pass-1"), "198.51.100.20")
                .getStatus()).isEqualTo(401);
        }
        assertThat(call("/api/v1/account/login",
            Map.of("email", "x9@example.com", "password", "Wrong-pass-1"), "198.51.100.20")
            .getStatus()).isEqualTo(429);

        for (int i = 0; i < 3; i++) {
            assertThat(call("/api/v1/account/password/reset/request",
                Map.of("email", "r" + i + "@example.com"), "198.51.100.30").getStatus()).isEqualTo(200);
        }
        assertThat(call("/api/v1/account/password/reset/request",
            Map.of("email", "r9@example.com"), "198.51.100.30").getStatus()).isEqualTo(429);
    }

    @Test
    void staffLoginIsLimitedPerAddressAcrossDifferentEmails() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(call("/api/v1/admin/auth/login",
                Map.of("email", "s" + i + "@example.com", "password", "Wrong-pass-1"), "198.51.100.40")
                .getStatus()).isEqualTo(401);
        }
        assertThat(call("/api/v1/admin/auth/login",
            Map.of("email", "s9@example.com", "password", "Wrong-pass-1"), "198.51.100.40")
            .getStatus()).isEqualTo(429);
        assertThat(call("/api/v1/admin/auth/login",
            Map.of("email", "s9@example.com", "password", "Wrong-pass-1"), "198.51.100.41")
            .getStatus()).isEqualTo(401);
    }

    private MockHttpServletResponse register(String email, String password, String ip) throws Exception {
        return call("/api/v1/account/register", Map.of("email", email, "password", password), ip);
    }

    private MockHttpServletResponse call(String path, Map<String, String> body, String ip) throws Exception {
        return mvc.perform(post(path)
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
            .header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body))
            .with(r -> {
                r.setRemoteAddr(ip);
                return r;
            })).andReturn().getResponse();
    }

    private List<String> templates(String email) {
        return jdbc.queryForList(
            "select template_key from notification_outbox where recipient_email = ? order by id",
            String.class, email);
    }
}
