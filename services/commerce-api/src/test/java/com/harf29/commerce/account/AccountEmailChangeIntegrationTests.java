package com.harf29.commerce.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.notification.NotificationOutboxRepository;
import com.harf29.commerce.notification.NotificationTemplateService;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
class AccountEmailChangeIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("account.login-max-attempts", () -> "100");
        registry.add("account.login-email-max-attempts", () -> "100");
        registry.add("account.register-max-attempts", () -> "100");
        registry.add("account.email-change-max-attempts", () -> "4");
        registry.add("account.mail.storefront-base-url", () -> "https://shop.example.test");
    }

    private static final String CSRF = "n09-fixed-csrf-token-for-integration-test";
    private static final String PASSWORD = "StrongPass-123";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountProperties properties;
    @Autowired NotificationOutboxRepository outbox;
    @Autowired NotificationTemplateService templates;

    @BeforeEach
    void clean() {
        properties.setExposeTestTokens(true);
        jdbc.update("delete from notification_outbox");
        jdbc.update("delete from customer_access_events");
        jdbc.update("delete from customer_email_changes");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
    }

    @AfterEach
    void restore() {
        properties.setExposeTestTokens(true);
    }

    @Test
    void happyPathKeepsAccountIdSwitchesLoginAndRevokesOtherSessions() throws Exception {
        long accountId = registerAndVerify("alice@example.test");
        String phone = login("alice@example.test");
        String laptop = login("alice@example.test");

        // A reset link mailed to the old address and queued mail must follow the change.
        MvcResult reset = mvc.perform(csrf(post("/api/v1/account/password/reset/request"), null)
            .content("{\"email\":\"alice@example.test\"}")).andExpect(status().isOk()).andReturn();
        String resetToken = json.readTree(reset.getResponse().getContentAsString()).path("testResetToken").asText();
        outbox.enqueue("queued-1", accountId, "alice@example.test", "PASSWORD_CHANGED", "{}");

        JsonNode requested = requestChange(phone, "alice2@example.test", PASSWORD, 202);
        assertThat(requested.path("accepted").asBoolean()).isTrue();
        String confirm = requested.path("testConfirmToken").asText();
        assertThat(confirm).hasSizeGreaterThan(30);

        JsonNode pending = json.readTree(mvc.perform(get("/api/v1/account/email-change").cookie(sessionCookie(phone)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(pending.path("pending").asBoolean()).isTrue();
        assertThat(pending.path("newEmailMasked").asText()).isEqualTo("a***@example.test");
        assertThat(pending.toString()).doesNotContain("alice2@example.test").doesNotContain(confirm);

        // Nothing changes before the new address is proven.
        tryLogin("alice2@example.test", PASSWORD, 401);
        tryLogin("alice@example.test", PASSWORD, 200);

        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), phone)
            .content("{\"token\":\"" + confirm + "\"}")).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("alice2@example.test");
        assertThat(jdbc.queryForObject("select normalized_email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("alice2@example.test");
        assertThat(jdbc.queryForObject("select count(*) from customer_accounts", Integer.class)).isEqualTo(1);

        // The confirming session survives, the other device is signed out.
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(phone))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(laptop))).andExpect(status().isUnauthorized());

        tryLogin("alice@example.test", PASSWORD, 401);
        tryLogin("alice2@example.test", PASSWORD, 200);

        // Old reset link is dead; queued notifications now go to the new address.
        mvc.perform(csrf(post("/api/v1/account/password/reset/confirm"), null)
            .content("{\"token\":\"" + resetToken + "\",\"newPassword\":\"AnotherPass-456\"}"))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject(
            "select recipient_email from notification_outbox where event_key = 'queued-1'", String.class))
            .isEqualTo("alice2@example.test");
        // The old address is told what happened.
        assertThat(jdbc.queryForObject(
            "select recipient_email from notification_outbox where template_key = 'EMAIL_CHANGED'", String.class))
            .isEqualTo("alice@example.test");

        // Audit trail: events exist and carry hashes, never raw addresses.
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_access_events where event_type in ('EMAIL_CHANGE_REQUESTED','EMAIL_CHANGE_CONFIRMED')",
            Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_access_events where email_hash like '%@%' or client_hash like '%@%'",
            Integer.class)).isZero();
    }

    @Test
    void wrongPasswordIsRejectedWithoutCreatingAChangeAndIsRateLimited() throws Exception {
        long accountId = registerAndVerify("pw@example.test");
        String session = login("pw@example.test");

        for (int i = 0; i < 4; i++) {
            requestChange(session, "pw2@example.test", "wrong-password-1", 403);
        }
        MvcResult limited = mvc.perform(csrf(post("/api/v1/account/email-change"), session)
            .content(body("pw2@example.test", PASSWORD))).andExpect(status().isTooManyRequests()).andReturn();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();
        assertThat(jdbc.queryForObject("select count(*) from customer_email_changes where account_id = ?",
            Integer.class, accountId)).isZero();
    }

    @Test
    void takenAddressGetsTheSameAnswerAsAFreeOneAndNeverReceivesAMail() throws Exception {
        registerAndVerify("bob@example.test");
        registerAndVerify("carol@example.test");
        String carol = login("carol@example.test");
        properties.setExposeTestTokens(false);

        JsonNode taken = requestChange(carol, "bob@example.test", PASSWORD, 202);
        JsonNode free = requestChange(carol, "carol2@example.test", PASSWORD, 202);

        assertThat(fieldNames(taken)).isEqualTo(fieldNames(free));
        assertThat(taken.path("accepted").asBoolean()).isTrue();
        // Re-request for the taken address: no confirmation mail to bob, notice only to carol's old address.
        requestChange(carol, "bob@example.test", PASSWORD, 202);
        assertThat(jdbc.queryForObject(
            "select count(*) from notification_outbox where recipient_email = 'bob@example.test'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
            "select count(*) from notification_outbox where recipient_email = 'carol@example.test' and template_key = 'EMAIL_CHANGE_NOTICE'",
            Integer.class)).isEqualTo(3);
        // Pending status looks identical to the free case, so the endpoint cannot be used to probe addresses.
        JsonNode pending = json.readTree(mvc.perform(get("/api/v1/account/email-change").cookie(sessionCookie(carol)))
            .andReturn().getResponse().getContentAsString());
        assertThat(pending.path("pending").asBoolean()).isTrue();
    }

    @Test
    void addressRegisteredByAnotherAccountBeforeConfirmationBlocksTheChange() throws Exception {
        long accountId = registerAndVerify("dave@example.test");
        String session = login("dave@example.test");
        String confirm = requestChange(session, "dave2@example.test", PASSWORD, 202).path("testConfirmToken").asText();

        registerAndVerify("dave2@example.test");

        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), session)
            .content("{\"token\":\"" + confirm + "\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("dave@example.test");
    }

    @Test
    void expiredAndReusedTokensAreRejected() throws Exception {
        registerAndVerify("erin@example.test");
        String session = login("erin@example.test");

        String expired = requestChange(session, "erin2@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        jdbc.update("update customer_email_changes set expires_at = now() - interval '1 minute'");
        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
            .content("{\"token\":\"" + expired + "\"}")).andExpect(status().isBadRequest());
        // An expired request is not shown as pending either.
        assertThat(json.readTree(mvc.perform(get("/api/v1/account/email-change").cookie(sessionCookie(session)))
            .andReturn().getResponse().getContentAsString()).path("pending").asBoolean()).isFalse();

        String fresh = requestChange(session, "erin2@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
            .content("{\"token\":\"" + fresh + "\"}")).andExpect(status().isOk());
        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
            .content("{\"token\":\"" + fresh + "\"}")).andExpect(status().isBadRequest());
        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
            .content("{\"token\":\"too-short\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void cancelLinkFromTheOldAddressInvalidatesThePendingChange() throws Exception {
        long accountId = registerAndVerify("frank@example.test");
        String session = login("frank@example.test");
        JsonNode requested = requestChange(session, "frank2@example.test", PASSWORD, 202);

        mvc.perform(csrf(post("/api/v1/account/email-change/cancel"), null)
            .content("{\"token\":\"" + requested.path("testCancelToken").asText() + "\"}"))
            .andExpect(status().isNoContent());

        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
            .content("{\"token\":\"" + requested.path("testConfirmToken").asText() + "\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(csrf(post("/api/v1/account/email-change/cancel"), null)
            .content("{\"token\":\"" + requested.path("testCancelToken").asText() + "\"}"))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("frank@example.test");
        assertThat(jdbc.queryForObject(
            "select status from customer_email_changes where account_id = ?", String.class, accountId)).isEqualTo("CANCELLED");
    }

    @Test
    void loggedInCustomerCanCancelHerOwnPendingChange() throws Exception {
        registerAndVerify("gina@example.test");
        String session = login("gina@example.test");
        String confirm = requestChange(session, "gina2@example.test", PASSWORD, 202).path("testConfirmToken").asText();

        mvc.perform(csrf(delete("/api/v1/account/email-change"), session)).andExpect(status().isNoContent());
        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
            .content("{\"token\":\"" + confirm + "\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void newerRequestSupersedesTheOlderOneAndConcurrentRequestsLeaveOnePending() throws Exception {
        long accountId = registerAndVerify("hana@example.test");
        String session = login("hana@example.test");

        String first = requestChange(session, "hana1@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        String second = requestChange(session, "hana2@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
            .content("{\"token\":\"" + first + "\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_email_changes where account_id = ? and status = 'PENDING'",
            Integer.class, accountId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select new_email from customer_email_changes where account_id = ? and status = 'PENDING'",
            String.class, accountId)).isEqualTo("hana2@example.test");

        // Parallel requests: the account lock serializes them; exactly one stays pending.
        jdbc.update("delete from customer_auth_rate_limits");
        properties.setEmailChangeMaxAttempts(50);
        try {
            ExecutorService pool = Executors.newFixedThreadPool(6);
            List<Callable<Integer>> jobs = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                String address = "hana-par" + i + "@example.test";
                jobs.add(() -> mvc.perform(csrf(post("/api/v1/account/email-change"), session)
                    .content(body(address, PASSWORD))).andReturn().getResponse().getStatus());
            }
            for (Future<Integer> result : pool.invokeAll(jobs)) assertThat(result.get()).isEqualTo(202);
            pool.shutdown();
        } finally {
            properties.setEmailChangeMaxAttempts(4);
        }
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_email_changes where account_id = ? and status = 'PENDING'",
            Integer.class, accountId)).isEqualTo(1);
        assertThat(second).isNotBlank();
    }

    @Test
    void concurrentConfirmationOfOneTokenSucceedsExactlyOnce() throws Exception {
        long accountId = registerAndVerify("ivy@example.test");
        String session = login("ivy@example.test");
        String confirm = requestChange(session, "ivy2@example.test", PASSWORD, 202).path("testConfirmToken").asText();

        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<Integer>> jobs = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            jobs.add(() -> mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), null)
                .content("{\"token\":\"" + confirm + "\"}")).andReturn().getResponse().getStatus());
        }
        int ok = 0;
        for (Future<Integer> result : pool.invokeAll(jobs)) if (result.get() == 200) ok++;
        pool.shutdown();

        assertThat(ok).isEqualTo(1);
        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("ivy2@example.test");
        assertThat(jdbc.queryForObject("select count(*) from notification_outbox where template_key = 'EMAIL_CHANGED'",
            Integer.class)).isEqualTo(1);
    }

    @Test
    void mailsGoToTheRightAddressesAndDoNotLeakTheNewAddressToTheOldOne() throws Exception {
        registerAndVerify("june@example.test");
        String session = login("june@example.test");
        properties.setExposeTestTokens(false);

        requestChange(session, "june-new@example.test", PASSWORD, 202);

        var rows = outbox.recent(10);
        var confirm = rows.stream().filter(r -> r.templateKey().equals("EMAIL_CHANGE_CONFIRM")).findFirst().orElseThrow();
        var notice = rows.stream().filter(r -> r.templateKey().equals("EMAIL_CHANGE_NOTICE")).findFirst().orElseThrow();
        assertThat(confirm.recipientEmail()).isEqualTo("june-new@example.test");
        assertThat(notice.recipientEmail()).isEqualTo("june@example.test");

        var confirmMail = templates.render(confirm);
        assertThat(confirmMail.text()).contains("https://shop.example.test/hesap/eposta-dogrula?token=");
        var noticeMail = templates.render(notice);
        assertThat(noticeMail.subject()).contains("e-posta değişikliği istendi");
        assertThat(noticeMail.text())
            .contains("https://shop.example.test/hesap/eposta-iptal?token=")
            .contains("j***@example.test")
            .doesNotContain("june-new@example.test");
    }

    @Test
    void sameAddressInvalidAddressAnonymousCallersAndNonPreviewDomainsAreRejected() throws Exception {
        registerAndVerify("kim@example.test");
        String session = login("kim@example.test");
        requestChange(session, "KIM@example.test", PASSWORD, 400);
        requestChange(session, "not-an-email", PASSWORD, 400);
        requestChange(session, "kim2@real-domain.com", PASSWORD, 400); // preview mode only allows @example.test

        mvc.perform(csrf(post("/api/v1/account/email-change"), null).content(body("x@example.test", PASSWORD)))
            .andExpect(status().isUnauthorized()); // no session
    }

    @Test
    void kvkkExportShowsPendingChangeMetadataButNoTokens() throws Exception {
        registerAndVerify("lea@example.test");
        String session = login("lea@example.test");
        JsonNode requested = requestChange(session, "lea2@example.test", PASSWORD, 202);

        String export = mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(session)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(export);
        assertThat(node.path("pendingEmailChange").path("newEmail").asText()).isEqualTo("lea2@example.test");
        assertThat(node.path("pendingEmailChange").has("expiresAt")).isTrue();
        assertThat(export)
            .doesNotContain(requested.path("testConfirmToken").asText())
            .doesNotContain(requested.path("testCancelToken").asText())
            .doesNotContain(jdbc.queryForObject("select confirm_token_hash from customer_email_changes", String.class));
    }

    // ---- helpers

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    private JsonNode requestChange(String session, String newEmail, String password, int expectedStatus) throws Exception {
        MvcResult result = mvc.perform(csrf(post("/api/v1/account/email-change"), session).content(body(newEmail, password)))
            .andExpect(status().is(expectedStatus)).andReturn();
        String content = result.getResponse().getContentAsString();
        return content.isBlank() ? json.createObjectNode() : json.readTree(content);
    }

    private String body(String newEmail, String password) {
        return "{\"currentPassword\":\"" + password + "\",\"newEmail\":\"" + newEmail + "\"}";
    }

    private MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder, String session) {
        builder.cookie(new Cookie("29harf_csrf", CSRF)).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON);
        if (session != null) builder.cookie(sessionCookie(session));
        return builder;
    }

    private Cookie sessionCookie(String token) {
        return new Cookie("29harf_session", token);
    }

    private long registerAndVerify(String email) throws Exception {
        MvcResult registered = mvc.perform(csrf(post("/api/v1/account/register"), null)
            .content("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}"))
            .andExpect(status().isCreated()).andReturn();
        String token = json.readTree(registered.getResponse().getContentAsString()).path("testVerificationToken").asText();
        mvc.perform(csrf(post("/api/v1/account/verify-email"), null).content("{\"token\":\"" + token + "\"}"))
            .andExpect(status().isOk());
        return jdbc.queryForObject("select id from customer_accounts where normalized_email = ?", Long.class, email);
    }

    private String login(String email) throws Exception {
        MvcResult result = tryLogin(email, PASSWORD, 200);
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        return setCookie.substring("29harf_session=".length(), setCookie.indexOf(';'));
    }

    private MvcResult tryLogin(String email, String password, int expected) throws Exception {
        return mvc.perform(csrf(post("/api/v1/account/login"), null)
            .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
            .andExpect(status().is(expected)).andReturn();
    }
}
