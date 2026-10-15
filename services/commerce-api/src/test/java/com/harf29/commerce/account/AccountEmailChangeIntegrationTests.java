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
    @Autowired TokenCodec tokens;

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

    // ---- undo window (round 5)

    @Test
    void oldAddressCanUndoAConfirmedChangeOnceWithinTheWindow() throws Exception {
        long accountId = registerAndVerify("uma@example.test");
        String phone = login("uma@example.test");
        String laptop = login("uma@example.test");
        MvcResult resetRequest = mvc.perform(csrf(post("/api/v1/account/password/reset/request"), null)
            .content("{\"email\":\"uma@example.test\"}")).andExpect(status().isOk()).andReturn();
        String staleReset = json.readTree(resetRequest.getResponse().getContentAsString()).path("testResetToken").asText();

        String confirm = requestChange(phone, "uma2@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        JsonNode confirmed = confirmChange(phone, confirm);
        String undoToken = confirmed.path("testUndoToken").asText();
        assertThat(undoToken).hasSizeGreaterThan(30);

        // Only the hash is stored; the raw token travels in the mail to the OLD address.
        assertThat(jdbc.queryForObject("select undo_token_hash from customer_email_changes", String.class))
            .isEqualTo(tokens.sha256(undoToken)).isNotEqualTo(undoToken);
        var changed = outbox.recent(10).stream().filter(r -> r.templateKey().equals("EMAIL_CHANGED")).findFirst().orElseThrow();
        assertThat(changed.recipientEmail()).isEqualTo("uma@example.test");
        var changedMail = templates.render(changed);
        assertThat(changedMail.text())
            .contains("https://shop.example.test/hesap/eposta-geri-al?token=" + undoToken)
            .contains("72 saat")
            .doesNotContain("uma2@example.test");

        // A newer request made by whoever holds the account is superseded by the undo.
        requestChange(phone, "uma3@example.test", PASSWORD, 202);

        JsonNode undone = json.readTree(mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null)
            .content("{\"token\":\"" + undoToken + "\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(undone.path("undone").asBoolean()).isTrue();
        String freshReset = undone.path("testResetToken").asText();

        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("uma@example.test");
        assertThat(jdbc.queryForObject("select normalized_email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("uma@example.test");
        assertThat(jdbc.queryForObject("select count(*) from customer_accounts", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select status from customer_email_changes where undone_at is not null", String.class))
            .isEqualTo("UNDONE");
        assertThat(jdbc.queryForObject("select count(*) from customer_email_changes where status = 'PENDING'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select undo_token_hash from customer_email_changes where status = 'UNDONE'", String.class)).isNull();
        assertThat(jdbc.queryForObject("select old_email from customer_email_changes where status = 'UNDONE'", String.class)).isNull();

        // Every session is gone, including the one that confirmed the change.
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(phone))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/account/me").cookie(sessionCookie(laptop))).andExpect(status().isUnauthorized());
        tryLogin("uma2@example.test", PASSWORD, 401);
        // The old password is dead too: the restored address cannot sign in until the reset completes.
        tryLogin("uma@example.test", PASSWORD, 401);

        // Single use.
        mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null)
            .content("{\"token\":\"" + undoToken + "\"}")).andExpect(status().isBadRequest());

        // The pre-existing reset link is dead; the fresh one (mailed to the restored address) works.
        mvc.perform(csrf(post("/api/v1/account/password/reset/confirm"), null)
            .content("{\"token\":\"" + staleReset + "\",\"newPassword\":\"AnotherPass-456\"}"))
            .andExpect(status().isBadRequest());
        var undoneMail = outbox.recent(10).stream().filter(r -> r.templateKey().equals("EMAIL_CHANGE_UNDONE")).findFirst().orElseThrow();
        assertThat(undoneMail.recipientEmail()).isEqualTo("uma@example.test");
        assertThat(templates.render(undoneMail).text())
            .contains("https://shop.example.test/hesap/parola-yenile?token=" + freshReset)
            .contains("geçersiz kılındı");
        mvc.perform(csrf(post("/api/v1/account/password/reset/confirm"), null)
            .content("{\"token\":\"" + freshReset + "\",\"newPassword\":\"AnotherPass-456\"}"))
            .andExpect(status().isNoContent());
        tryLogin("uma@example.test", "AnotherPass-456", 200);
        tryLogin("uma@example.test", PASSWORD, 401);

        assertThat(jdbc.queryForObject(
            "select count(*) from customer_access_events where event_type = 'EMAIL_CHANGE_UNDONE'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select count(*) from customer_access_events where email_hash like '%@%' or client_hash like '%@%'",
            Integer.class)).isZero();
    }

    @Test
    void undoIsRejectedAfterTheWindowClosedOrWhenTheWindowIsDisabled() throws Exception {
        long accountId = registerAndVerify("vera@example.test");
        String session = login("vera@example.test");
        String confirm = requestChange(session, "vera2@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        String undoToken = confirmChange(session, confirm).path("testUndoToken").asText();

        jdbc.update("update customer_email_changes set undo_expires_at = now() - interval '1 minute'");
        mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null)
            .content("{\"token\":\"" + undoToken + "\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("vera2@example.test");

        // Window disabled (0 hours): no undo token is created or mailed.
        long previous = properties.getEmailChangeUndoHours();
        properties.setEmailChangeUndoHours(0);
        try {
            String confirmAgain = requestChange(session, "vera3@example.test", PASSWORD, 202).path("testConfirmToken").asText();
            JsonNode result = confirmChange(session, confirmAgain);
            assertThat(result.has("testUndoToken")).isFalse();
            assertThat(jdbc.queryForObject(
                "select count(*) from customer_email_changes where status = 'CONFIRMED' and undo_token_hash is not null and undo_expires_at > now()",
                Integer.class)).isZero();
            var changed = outbox.recent(10).stream().filter(r -> r.templateKey().equals("EMAIL_CHANGED")).findFirst().orElseThrow();
            assertThat(templates.render(changed).text()).doesNotContain("eposta-geri-al");
        } finally {
            properties.setEmailChangeUndoHours(previous);
        }
    }

    @Test
    void undoIsRejectedWhenTheAddressChangedAgainOrTheOldAddressWasTaken() throws Exception {
        long accountId = registerAndVerify("wanda@example.test");
        String session = login("wanda@example.test");
        String first = requestChange(session, "wanda2@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        String firstUndo = confirmChange(session, first).path("testUndoToken").asText();

        // Someone registers the freed old address: it cannot be handed back.
        registerAndVerify("wanda@example.test");
        mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null)
            .content("{\"token\":\"" + firstUndo + "\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("wanda2@example.test");
        assertThat(jdbc.queryForObject("select count(*) from customer_accounts", Integer.class)).isEqualTo(2);

        // A later change replaces the state the first undo link described.
        String session2 = login("wanda2@example.test");
        String second = requestChange(session2, "wanda3@example.test", PASSWORD, 202).path("testConfirmToken").asText();
        confirmChange(session2, second);
        jdbc.update("delete from customer_accounts where normalized_email = 'wanda@example.test'");
        mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null)
            .content("{\"token\":\"" + firstUndo + "\"}")).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select email from customer_accounts where id = ?", String.class, accountId))
            .isEqualTo("wanda3@example.test");
    }

    @Test
    void undoEndpointIsRateLimitedPerClientAndRejectsMalformedTokens() throws Exception {
        mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null).content("{\"token\":\"short\"}"))
            .andExpect(status().isBadRequest());
        mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null).content("{}"))
            .andExpect(status().isBadRequest());
        String bogus = "z".repeat(43);
        int limit = 4 * 8; // email-change-max-attempts (4 in this test) x 8
        for (int i = 0; i < limit; i++) {
            mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null)
                .content("{\"token\":\"" + bogus + "\"}"));
        }
        MvcResult limited = mvc.perform(csrf(post("/api/v1/account/email-change/undo"), null)
            .content("{\"token\":\"" + bogus + "\"}")).andExpect(status().isTooManyRequests()).andReturn();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();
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

    private JsonNode confirmChange(String session, String confirmToken) throws Exception {
        return json.readTree(mvc.perform(csrf(post("/api/v1/account/email-change/confirm"), session)
            .content("{\"token\":\"" + confirmToken + "\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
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
