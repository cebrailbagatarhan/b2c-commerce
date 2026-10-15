package com.harf29.commerce.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.approval.ApprovalProperties;
import com.harf29.commerce.approval.ApprovalService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
class StaffTwoFactorIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String ADMIN_EMAIL = "root-2fa@example.test";
    static final String ADMIN_PASSWORD = "RootAdminStrongPass-123";
    static final String SUPPORT_EMAIL = "support-2fa@example.test";
    static final String SUPPORT_PASSWORD = "SupportStrongPass-123";
    static final String CSRF = "staff-2fa-csrf-token";
    /** Rotation fixtures: a current key and one older key, both fixed so the context is deterministic. */
    static final String CURRENT_KEY = Base64.getEncoder().encodeToString("current-key-0123456789abcdefghij".getBytes(StandardCharsets.US_ASCII));
    static final String OLD_KEY = Base64.getEncoder().encodeToString("older-key-9876543210zyxwvutsrqp!".getBytes(StandardCharsets.US_ASCII));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> ADMIN_EMAIL);
        registry.add("staff.bootstrap-password", () -> ADMIN_PASSWORD);
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.totp-encryption-key", () -> CURRENT_KEY);
        registry.add("staff.totp-encryption-key-previous", () -> OLD_KEY);
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_2fa");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired StaffProperties staffProperties;
    @Autowired StaffTotpCipher currentCipher;
    @Autowired ApprovalProperties approvalProperties;
    @Autowired ApprovalService approvals;
    @Autowired StaffBootstrapSeeder bootstrapSeeder;
    @Autowired StaffSessionRepository sessionRepository;
    @Autowired com.harf29.commerce.account.TokenCodec tokens;

    @BeforeEach
    void reset() {
        jdbc.update("delete from staff_login_challenges");
        jdbc.update("delete from staff_recovery_codes");
        jdbc.update("delete from staff_totp_credentials");
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from approval_requests");
        jdbc.update("delete from staff_accounts where normalized_email <> ?", ADMIN_EMAIL);
        jdbc.update("update staff_accounts set status='ACTIVE', must_change_password=false where normalized_email = ?", ADMIN_EMAIL);
        jdbc.update("delete from customer_auth_rate_limits");
        staffProperties.setTwoFactorRequiredRoles("");
        approvalProperties.setStaffActionsEnabled(false);
    }

    // ---- enrolment and sign-in ------------------------------------------------------------------

    @Test
    void enrolmentThenTwoStepSignInWithReplayDriftAndRecoveryCodes() throws Exception {
        Cookie first = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        Cookie other = login(ADMIN_EMAIL, ADMIN_PASSWORD);

        // Re-authentication is required to start; the secret travels in the body only, never cached.
        mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/start", first, Map.of("password", "wrong-password-1")))
            .andExpect(status().isBadRequest());
        MvcResult started = mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/start", first, Map.of("password", ADMIN_PASSWORD)))
            .andExpect(status().isOk()).andReturn();
        assertThat(started.getResponse().getHeader("Cache-Control")).contains("no-store");
        JsonNode enrolment = json.readTree(started.getResponse().getContentAsString());
        String base32 = enrolment.path("secret").asText();
        byte[] secret = Totp.fromBase32(base32);
        assertThat(secret).hasSize(20);
        assertThat(enrolment.path("otpauthUri").asText())
            .startsWith("otpauth://totp/").contains("secret=" + base32).contains("issuer=");
        JsonNode pendingStatus = json.readTree(twoFactorStatus(first));
        assertThat(pendingStatus.path("enabled").asBoolean()).isFalse();
        assertThat(pendingStatus.path("pendingEnrolment").asBoolean()).isTrue();
        assertThat(pendingStatus.path("available").asBoolean()).isTrue();

        // Stored encrypted: neither the raw secret nor its Base32 form is in the row.
        byte[] stored = jdbc.queryForObject("select secret_ciphertext from staff_totp_credentials", byte[].class);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(base32)
            .doesNotContain(new String(secret, StandardCharsets.ISO_8859_1));
        // A pending credential does not change sign-in.
        assertThat(loginRaw(ADMIN_EMAIL, ADMIN_PASSWORD).path("twoFactorRequired").isMissingNode()).isTrue();

        long step = currentStep();
        mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/confirm", first, Map.of("code", "000000")))
            .andExpect(status().isBadRequest());
        JsonNode confirmed = json.readTree(mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/confirm", first,
            Map.of("code", Totp.code(secret, step)))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<String> recovery = new ArrayList<>();
        confirmed.path("recoveryCodes").forEach(node -> recovery.add(node.asText()));
        assertThat(recovery).hasSize(10).doesNotHaveDuplicates().allMatch(code -> code.matches("[A-Z2-9]{5}-[A-Z2-9]{5}"));

        // Recovery codes are stored as keyed hashes only.
        assertThat(jdbc.queryForObject("select count(*) from staff_recovery_codes", Long.class)).isEqualTo(10L);
        for (String code : recovery) {
            assertThat(jdbc.queryForObject("select count(*) from staff_recovery_codes where code_hash = ? or code_hash = ?",
                Long.class, code, code.replace("-", ""))).isZero();
        }
        // Enabling signs out every other session but keeps the current one.
        mvc.perform(get("/api/v1/admin/auth/me").cookie(other)).andExpect(status().isUnauthorized());
        JsonNode me = json.readTree(mvc.perform(get("/api/v1/admin/auth/me").cookie(first))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(me.path("twoFactorEnabled").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'STAFF_2FA_ENABLED'", Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select string_agg(metadata::text, ' ') from staff_audit_events where action like 'STAFF_2FA%'", String.class))
            .doesNotContain(base32).doesNotContain(recovery.get(0));

        // Step one: correct password gives a ticket, no cookie, and the ticket opens no door.
        MvcResult step1 = mvc.perform(loginRequest(ADMIN_EMAIL, ADMIN_PASSWORD)).andExpect(status().isOk()).andReturn();
        assertThat(step1.getResponse().getHeader("Set-Cookie")).isNull();
        String challenge = json.readTree(step1.getResponse().getContentAsString()).path("challenge").asText();
        assertThat(json.readTree(step1.getResponse().getContentAsString()).path("twoFactorRequired").asBoolean()).isTrue();
        assertThat(challenge).hasSizeGreaterThan(30);
        assertThat(jdbc.queryForObject("select token_hash from staff_login_challenges", String.class)).isNotEqualTo(challenge);
        mvc.perform(get("/api/v1/admin/auth/me").cookie(new Cookie("29harf_staff", challenge))).andExpect(status().isUnauthorized());
        // A wrong password never reveals whether a second factor exists.
        mvc.perform(loginRequest(ADMIN_EMAIL, "WrongPassword-12345")).andExpect(status().isUnauthorized());

        // Replay: the code that confirmed enrolment (and any earlier step) is spent.
        mvc.perform(secondStep(challenge, Totp.code(secret, step))).andExpect(status().isBadRequest());
        mvc.perform(secondStep(challenge, Totp.code(secret, step - 1))).andExpect(status().isBadRequest());
        // Out of the +-1 window.
        mvc.perform(secondStep(challenge, Totp.code(secret, step + 5))).andExpect(status().isBadRequest());
        // The next step is inside the window (clock drift) and works, with spaces tolerated.
        String drift = Totp.code(secret, step + 1);
        MvcResult done = mvc.perform(secondStep(challenge, drift.substring(0, 3) + " " + drift.substring(3)))
            .andExpect(status().isOk()).andReturn();
        Cookie session = new Cookie("29harf_staff", cookieValue(done, "29harf_staff"));
        assertThat(done.getResponse().getHeader("Cache-Control")).contains("no-store");
        mvc.perform(get("/api/v1/admin/auth/me").cookie(session)).andExpect(status().isOk());
        // The ticket and the code are single use.
        mvc.perform(secondStep(challenge, Totp.code(secret, step + 1))).andExpect(status().isGone());
        String again = challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD);
        mvc.perform(secondStep(again, drift)).andExpect(status().isBadRequest());

        // A recovery code signs in once; dashes and case do not matter.
        MvcResult viaRecovery = mvc.perform(secondStep(again, recovery.get(0).toLowerCase())).andExpect(status().isOk()).andReturn();
        assertThat(cookieValue(viaRecovery, "29harf_staff")).isNotBlank();
        assertThat(jdbc.queryForObject("select count(*) from staff_recovery_codes where used_at is not null", Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'STAFF_2FA_RECOVERY_USED'", Long.class)).isEqualTo(1L);
        String third = challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD);
        mvc.perform(secondStep(third, recovery.get(0))).andExpect(status().isBadRequest());
        mvc.perform(secondStep(third, recovery.get(1).replace("-", ""))).andExpect(status().isOk());
        assertThat(json.readTree(twoFactorStatus(first)).path("recoveryCodesRemaining").asInt()).isEqualTo(8);
        // A signed-in audit trail records that the second factor was used, without codes.
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'STAFF_LOGIN' and metadata @> '{\"twoFactor\": true}'", Long.class))
            .isGreaterThanOrEqualTo(3L);
    }

    @Test
    void secondStepIsCsrfProtectedAndRejectsGarbageTickets() throws Exception {
        mvc.perform(post("/api/v1/admin/auth/login/2fa").contentType(MediaType.APPLICATION_JSON)
            .content("{\"challenge\":\"x\",\"code\":\"123456\"}")).andExpect(status().isForbidden());
        mvc.perform(secondStep("short", "123456")).andExpect(status().isGone());
        mvc.perform(secondStep("a".repeat(43), "123456")).andExpect(status().isGone());
        mvc.perform(secondStep(null, null)).andExpect(status().isGone());
    }

    @Test
    void expiredTicketsAndTooManyWrongCodesLockTheSecondStep() throws Exception {
        byte[] secret = enrolAdmin();
        String challenge = challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD);
        jdbc.update("update staff_login_challenges set expires_at = now() - interval '1 second'");
        mvc.perform(secondStep(challenge, Totp.code(secret, currentStep() + 1))).andExpect(status().isGone());

        // Five wrong codes burn the ticket; the sixth try (even a correct code on a fresh ticket) is rate limited.
        String burned = challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD);
        for (int i = 0; i < 4; i++) mvc.perform(secondStep(burned, "000000")).andExpect(status().isBadRequest());
        mvc.perform(secondStep(burned, "000000")).andExpect(status().isGone());
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'STAFF_2FA_LOCKOUT'", Long.class)).isEqualTo(1L);
        // The correct code no longer helps on the burned ticket.
        mvc.perform(secondStep(burned, Totp.code(secret, currentStep() + 1))).andExpect(status().isGone());
        String fresh = challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD);
        // Five attempts were spent on the burned ticket; the sixth on this account is blocked by the limiter.
        mvc.perform(secondStep(fresh, Totp.code(secret, currentStep() + 1))).andExpect(status().isTooManyRequests());
        mvc.perform(secondStep(fresh, Totp.code(secret, currentStep() + 1))).andExpect(status().isTooManyRequests());
        assertThat(jdbc.queryForObject("select count(*) from staff_sessions where revoked_at is null", Long.class)).isZero();
    }

    @Test
    void disablingNeedsPasswordAndCodeAndSignsOutOtherSessions() throws Exception {
        byte[] secret = enrolAdmin();
        Cookie session = rawSession(ADMIN_EMAIL);
        Cookie other = rawSession(ADMIN_EMAIL);

        mvc.perform(postJson("/api/v1/admin/auth/2fa/disable", session, Map.of("password", "bad-password-123", "code", Totp.code(secret, currentStep() + 1))))
            .andExpect(status().isBadRequest());
        mvc.perform(postJson("/api/v1/admin/auth/2fa/disable", session, Map.of("password", ADMIN_PASSWORD, "code", "000000")))
            .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from staff_totp_credentials", Long.class)).isEqualTo(1L);

        mvc.perform(postJson("/api/v1/admin/auth/2fa/disable", session, Map.of("password", ADMIN_PASSWORD, "code", Totp.code(secret, currentStep() + 1))))
            .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select count(*) from staff_totp_credentials", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from staff_recovery_codes", Long.class)).isZero();
        mvc.perform(get("/api/v1/admin/auth/me").cookie(other)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/auth/me").cookie(session)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'STAFF_2FA_DISABLED'", Long.class)).isEqualTo(1L);
        // Back to password-only sign-in.
        assertThat(loginRaw(ADMIN_EMAIL, ADMIN_PASSWORD).path("twoFactorRequired").isMissingNode()).isTrue();
    }

    @Test
    void recoveryCodesCanBeRegeneratedWhichInvalidatesTheOldOnes() throws Exception {
        byte[] secret = enrolAdmin();
        Cookie session = rawSession(ADMIN_EMAIL);
        List<String> oldCodes = jdbc.queryForList("select code_hash from staff_recovery_codes", String.class);
        mvc.perform(postJson("/api/v1/admin/auth/2fa/recovery-codes", session, Map.of("password", ADMIN_PASSWORD, "code", "ABCDE-FGHJK")))
            .andExpect(status().isBadRequest());
        JsonNode fresh = json.readTree(mvc.perform(postJson("/api/v1/admin/auth/2fa/recovery-codes", session,
            Map.of("password", ADMIN_PASSWORD, "code", Totp.code(secret, currentStep() + 1))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(fresh.path("recoveryCodes")).hasSize(10);
        List<String> newCodes = jdbc.queryForList("select code_hash from staff_recovery_codes", String.class);
        assertThat(newCodes).hasSize(10).doesNotContainAnyElementsOf(oldCodes);
    }

    // ---- required roles -------------------------------------------------------------------------

    @Test
    void requiredRolesMustEnrolBeforeAnythingElseAndCannotDisable() throws Exception {
        long supportId = seed(SUPPORT_EMAIL, SUPPORT_PASSWORD, "SUPPORT");
        staffProperties.setTwoFactorRequiredRoles("SUPPORT");
        Cookie session = login(SUPPORT_EMAIL, SUPPORT_PASSWORD);

        JsonNode me = json.readTree(mvc.perform(get("/api/v1/admin/auth/me").cookie(session))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(me.path("twoFactorEnrolmentRequired").asBoolean()).isTrue();
        assertThat(me.path("twoFactorEnabled").asBoolean()).isFalse();
        // Everything but the enrolment endpoints is blocked server-side.
        MvcResult blocked = mvc.perform(get("/api/v1/admin/overview").cookie(session)).andExpect(status().isForbidden()).andReturn();
        assertThat(blocked.getResponse().getContentAsString()).contains("TWO_FACTOR_ENROLMENT_REQUIRED");
        mvc.perform(get("/api/v1/admin/auth/2fa").cookie(session)).andExpect(status().isOk());

        JsonNode started = json.readTree(mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/start", session, Map.of("password", SUPPORT_PASSWORD)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        byte[] secret = Totp.fromBase32(started.path("secret").asText());
        mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/confirm", session, Map.of("code", Totp.code(secret, currentStep()))))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/overview").cookie(session)).andExpect(status().isOk());

        mvc.perform(postJson("/api/v1/admin/auth/2fa/disable", session,
            Map.of("password", SUPPORT_PASSWORD, "code", Totp.code(secret, currentStep() + 1))))
            .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from staff_totp_credentials where staff_account_id = ?", Long.class, supportId)).isEqualTo(1L);
    }

    // ---- administrative reset -------------------------------------------------------------------

    @Test
    void adminResetRemovesTheSecondFactorSignsOutAndIsAudited() throws Exception {
        long supportId = seed(SUPPORT_EMAIL, SUPPORT_PASSWORD, "SUPPORT");
        byte[] secret = enrolStaff(SUPPORT_EMAIL, SUPPORT_PASSWORD);
        assertThat(secret).hasSize(20);
        Cookie supportSession = rawSession(SUPPORT_EMAIL);
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);

        // The staff list exposes only the status.
        JsonNode list = json.readTree(mvc.perform(get("/api/v1/admin/staff").cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        boolean listed = false;
        for (JsonNode item : list.path("items")) {
            if (item.path("id").asLong() == supportId) {
                listed = true;
                assertThat(item.path("twoFactorEnabled").asBoolean()).isTrue();
            }
            assertThat(item.toString()).doesNotContain("secret").doesNotContain("recovery");
        }
        assertThat(listed).isTrue();

        // Non-admins cannot reset; nobody resets their own factor; a member without 2FA is a conflict.
        mvc.perform(postJson("/api/v1/admin/staff/" + supportId + "/reset-2fa", supportSession, Map.of())).andExpect(status().isForbidden());
        long rootId = jdbc.queryForObject("select id from staff_accounts where normalized_email = ?", Long.class, ADMIN_EMAIL);
        mvc.perform(postJson("/api/v1/admin/staff/" + rootId + "/reset-2fa", admin, Map.of())).andExpect(status().isConflict());

        JsonNode reset = json.readTree(mvc.perform(postJson("/api/v1/admin/staff/" + supportId + "/reset-2fa", admin, Map.of()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(reset.path("twoFactorEnabled").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from staff_totp_credentials", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from staff_recovery_codes", Long.class)).isZero();
        mvc.perform(get("/api/v1/admin/auth/me").cookie(supportSession)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("""
            select count(*) from staff_audit_events
             where action = 'STAFF_2FA_RESET' and staff_account_id = ? and target_key = ?
            """, Long.class, rootId, Long.toString(supportId))).isEqualTo(1L);
        mvc.perform(postJson("/api/v1/admin/staff/" + supportId + "/reset-2fa", admin, Map.of())).andExpect(status().isConflict());
        // Password-only sign-in works again.
        assertThat(loginRaw(SUPPORT_EMAIL, SUPPORT_PASSWORD).path("twoFactorRequired").isMissingNode()).isTrue();
    }

    @Test
    void adminResetWaitsForASecondApproverWhenStaffActionsNeedApproval() throws Exception {
        long supportId = seed(SUPPORT_EMAIL, SUPPORT_PASSWORD, "SUPPORT");
        enrolStaff(SUPPORT_EMAIL, SUPPORT_PASSWORD);
        long secondAdmin = seed("second-admin@example.test", "SecondAdminPass-123", "ADMIN");
        approvalProperties.setStaffActionsEnabled(true);
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);

        JsonNode pending = json.readTree(mvc.perform(postJson("/api/v1/admin/staff/" + supportId + "/reset-2fa", admin, Map.of()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String key = pending.path("pendingApprovalKey").asText();
        assertThat(key).startsWith("apr_");
        assertThat(pending.path("twoFactorEnabled").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from staff_totp_credentials", Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("select type from approval_requests where approval_key = ?", String.class, key))
            .isEqualTo("STAFF_TWO_FACTOR_RESET");

        int version = jdbc.queryForObject("select version from approval_requests where approval_key = ?", Integer.class, key);
        long rootId = jdbc.queryForObject("select id from staff_accounts where normalized_email = ?", Long.class, ADMIN_EMAIL);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
            () -> approvals.approve(key, version, new StaffPrincipal(rootId, ADMIN_EMAIL, Set.of("ADMIN")), "kendi talebim"));
        approvals.approve(key, version, new StaffPrincipal(secondAdmin, "second-admin@example.test", Set.of("ADMIN")), "uygun");

        assertThat(jdbc.queryForObject("select count(*) from staff_totp_credentials", Long.class)).isZero();
        assertThat(jdbc.queryForObject("""
            select count(*) from staff_audit_events
             where action = 'STAFF_2FA_RESET' and staff_account_id = ? and metadata->>'approval' = ?
            """, Long.class, secondAdmin, key)).isEqualTo(1L);
    }

    @Test
    void operatorBootstrapFlagRemovesALostSecondFactor() throws Exception {
        byte[] secret = enrolAdmin();
        assertThat(secret).isNotEmpty();
        staffProperties.setBootstrapResetTwoFactor(true);
        try {
            bootstrapSeeder.run();
        } finally {
            staffProperties.setBootstrapResetTwoFactor(false);
        }
        assertThat(jdbc.queryForObject("select count(*) from staff_totp_credentials", Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'STAFF_BOOTSTRAP_2FA_RESET'", Long.class)).isEqualTo(1L);
        assertThat(loginRaw(ADMIN_EMAIL, ADMIN_PASSWORD).path("twoFactorRequired").isMissingNode()).isTrue();
    }

    // ---- key rotation ---------------------------------------------------------------------------

    @Test
    void signInReEncryptsAnOldKeySecretWithTheCurrentKeyAndKeepsReplayProtection() throws Exception {
        byte[] secret = enrolAdmin();
        long adminId = adminId();
        StaffTotpCipher old = oldCipher();
        moveToOldKey(adminId, secret, old);
        assertThat(fingerprintOf(adminId)).isEqualTo(old.fingerprint()).isNotEqualTo(currentCipher.fingerprint());

        long step = currentStep() + 1;
        String challenge = challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD);
        mvc.perform(secondStep(challenge, Totp.code(secret, step))).andExpect(status().isOk());

        // Lazy rotation: now on the current key, still the same secret, and the step stays spent.
        assertThat(fingerprintOf(adminId)).isEqualTo(currentCipher.fingerprint());
        byte[] stored = jdbc.queryForObject("select secret_ciphertext from staff_totp_credentials", byte[].class);
        assertThat(currentCipher.decrypt(adminId, stored)).isEqualTo(secret);
        assertThat(jdbc.queryForObject("select last_used_step from staff_totp_credentials", Long.class)).isEqualTo(step);
        String again = challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD);
        mvc.perform(secondStep(again, Totp.code(secret, step))).andExpect(status().isBadRequest());
        mvc.perform(secondStep(again, Totp.code(secret, step - 1))).andExpect(status().isBadRequest());
    }

    @Test
    void recoveryCodeIssuedUnderAnOldKeyStillWorksOnceAndRotatesTheSecret() throws Exception {
        byte[] secret = enrolAdmin();
        long adminId = adminId();
        StaffTotpCipher old = oldCipher();
        moveToOldKey(adminId, secret, old);
        jdbc.update("delete from staff_recovery_codes");
        jdbc.update("insert into staff_recovery_codes(staff_account_id, code_hash, hash_key_fingerprint) values (?, ?, ?)",
            adminId, old.hashRecoveryCode("ABCDE23456"), old.fingerprint());
        // A legacy row (written before V48) has no fingerprint at all.
        jdbc.update("insert into staff_recovery_codes(staff_account_id, code_hash) values (?, ?)",
            adminId, old.hashRecoveryCode("FGHJK45678"));

        mvc.perform(secondStep(challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD), "abcde-23456")).andExpect(status().isOk());
        assertThat(fingerprintOf(adminId)).isEqualTo(currentCipher.fingerprint());
        mvc.perform(secondStep(challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD), "ABCDE23456")).andExpect(status().isBadRequest());
        mvc.perform(secondStep(challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD), "FGHJK-45678")).andExpect(status().isOk());

        // Recovery codes generated now are hashed under (and tagged with) the current key.
        Cookie session = rawSession(ADMIN_EMAIL);
        long step = currentStep() + 1;
        mvc.perform(postJson("/api/v1/admin/auth/2fa/recovery-codes", session,
            Map.of("password", ADMIN_PASSWORD, "code", Totp.code(secret, step)))).andExpect(status().isOk());
        assertThat(jdbc.queryForList("select distinct hash_key_fingerprint from staff_recovery_codes", String.class))
            .containsExactly(currentCipher.fingerprint());
    }

    @Test
    void aKeyThatIsNotConfiguredFailsClosedAndNeverIssuesASession() throws Exception {
        byte[] secret = enrolAdmin();
        long adminId = adminId();
        StaffTotpCipher stranger = cipherFor(Base64.getEncoder().encodeToString("ZYXWVUTSRQPONMLKZYXWVUTSRQPONMLK".getBytes(StandardCharsets.US_ASCII)));
        moveToOldKey(adminId, secret, stranger);

        MvcResult result = mvc.perform(secondStep(challengeFor(ADMIN_EMAIL, ADMIN_PASSWORD), Totp.code(secret, currentStep() + 1)))
            .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(result.getResponse().getHeader("Set-Cookie")).isNull();
        // Nothing was rewritten and the row is untouched.
        assertThat(fingerprintOf(adminId)).isEqualTo(stranger.fingerprint());
    }

    @Test
    void rekeyJobDryRunReportsWithoutWritingAndRealRunIsOffByDefault() throws Exception {
        byte[] secret = enrolAdmin();
        long adminId = adminId();
        StaffTotpCipher old = oldCipher();
        moveToOldKey(adminId, secret, old);
        Cookie admin = rawSession(ADMIN_EMAIL);

        JsonNode dry = json.readTree(mvc.perform(postJson("/api/v1/admin/staff/two-factor-rekey", admin, Map.of()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(dry.path("dryRun").asBoolean()).isTrue();
        assertThat(dry.path("total").asInt()).isEqualTo(1);
        assertThat(dry.path("rotated").asInt()).isEqualTo(1);
        assertThat(dry.path("unreadable").asInt()).isZero();
        assertThat(dry.path("previousKeysConfigured").asInt()).isEqualTo(1);
        assertThat(fingerprintOf(adminId)).isEqualTo(old.fingerprint());

        // Writing needs the explicit switch; the default is off.
        assertThat(staffProperties.isTotpRekeyEnabled()).isFalse();
        mvc.perform(postJson("/api/v1/admin/staff/two-factor-rekey?dryRun=false", admin, Map.of()))
            .andExpect(status().isConflict());
        assertThat(fingerprintOf(adminId)).isEqualTo(old.fingerprint());
    }

    @Test
    void rekeyJobRotatesEveryReadableSecretAndReportsTheRest() throws Exception {
        byte[] adminSecret = enrolAdmin();
        long adminId = adminId();
        long supportId = seed(SUPPORT_EMAIL, SUPPORT_PASSWORD, "SUPPORT");
        byte[] supportSecret = enrolStaff(SUPPORT_EMAIL, SUPPORT_PASSWORD);
        StaffTotpCipher old = oldCipher();
        StaffTotpCipher stranger = cipherFor(Base64.getEncoder().encodeToString("0987654321zyxwvu0987654321zyxwvu".getBytes(StandardCharsets.US_ASCII)));
        moveToOldKey(adminId, adminSecret, old);
        moveToOldKey(supportId, supportSecret, stranger);
        Cookie admin = rawSession(ADMIN_EMAIL);

        staffProperties.setTotpRekeyEnabled(true);
        try {
            JsonNode report = json.readTree(mvc.perform(postJson("/api/v1/admin/staff/two-factor-rekey?dryRun=false", admin, Map.of()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertThat(report.path("dryRun").asBoolean()).isFalse();
            assertThat(report.path("total").asInt()).isEqualTo(2);
            assertThat(report.path("rotated").asInt()).isEqualTo(1);
            assertThat(report.path("unreadable").asInt()).isEqualTo(1);
            assertThat(report.path("alreadyCurrent").asInt()).isZero();

            assertThat(fingerprintOf(adminId)).isEqualTo(currentCipher.fingerprint());
            byte[] stored = jdbc.queryForObject("select secret_ciphertext from staff_totp_credentials where staff_account_id = ?",
                byte[].class, adminId);
            assertThat(currentCipher.decrypt(adminId, stored)).isEqualTo(adminSecret);
            assertThat(fingerprintOf(supportId)).isEqualTo(stranger.fingerprint()); // unreadable: untouched

            // Idempotent: a second run has nothing readable left to do.
            JsonNode second = json.readTree(mvc.perform(postJson("/api/v1/admin/staff/two-factor-rekey?dryRun=false", admin, Map.of()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertThat(second.path("rotated").asInt()).isZero();
            assertThat(second.path("alreadyCurrent").asInt()).isEqualTo(1);
            assertThat(second.path("unreadable").asInt()).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                select count(*) from staff_audit_events where action = 'STAFF_2FA_REKEY'
                   and metadata::text not like '%secret%'
                """, Long.class)).isEqualTo(2L);
        } finally {
            staffProperties.setTotpRekeyEnabled(false);
        }
    }

    @Test
    void rekeyJobIsAdminOnly() throws Exception {
        seed(SUPPORT_EMAIL, SUPPORT_PASSWORD, "SUPPORT");
        Cookie support = rawSession(SUPPORT_EMAIL);
        mvc.perform(postJson("/api/v1/admin/staff/two-factor-rekey", support, Map.of())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/staff/two-factor-rekey").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF))
            .andExpect(status().isUnauthorized());
    }

    // ---- helpers --------------------------------------------------------------------------------

    private long adminId() {
        return jdbc.queryForObject("select id from staff_accounts where normalized_email = ?", Long.class, ADMIN_EMAIL);
    }

    private String fingerprintOf(long staffId) {
        return jdbc.queryForObject("select key_fingerprint from staff_totp_credentials where staff_account_id = ?",
            String.class, staffId);
    }

    private static StaffTotpCipher cipherFor(String base64Key) {
        StaffProperties properties = new StaffProperties();
        properties.setTotpEncryptionKey(base64Key);
        return new StaffTotpCipher(properties, new org.springframework.mock.env.MockEnvironment());
    }

    private static StaffTotpCipher oldCipher() {
        return cipherFor(OLD_KEY);
    }

    /** Puts the credential back into the state before a rotation: encrypted under {@code writer}. */
    private void moveToOldKey(long staffId, byte[] secret, StaffTotpCipher writer) {
        jdbc.update("update staff_totp_credentials set secret_ciphertext = ?, key_fingerprint = ? where staff_account_id = ?",
            writer.encrypt(staffId, secret), writer.fingerprint(), staffId);
    }

    private long currentStep() {
        return Totp.stepAt(System.currentTimeMillis() / 1000);
    }

    private byte[] enrolAdmin() throws Exception {
        return enrolStaff(ADMIN_EMAIL, ADMIN_PASSWORD);
    }

    /** Enrols and returns the secret; leaves last_used_step at the confirming step. */
    private byte[] enrolStaff(String email, String password) throws Exception {
        Cookie session = login(email, password);
        JsonNode started = json.readTree(mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/start", session, Map.of("password", password)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        byte[] secret = Totp.fromBase32(started.path("secret").asText());
        mvc.perform(postJson("/api/v1/admin/auth/2fa/enroll/confirm", session, Map.of("code", Totp.code(secret, currentStep()))))
            .andExpect(status().isOk());
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        return secret;
    }

    /** A valid session without going through sign-in (a TOTP step can be consumed once per 30 s). */
    private Cookie rawSession(String email) {
        long id = jdbc.queryForObject("select id from staff_accounts where normalized_email = ?", Long.class, email);
        String raw = tokens.randomToken();
        sessionRepository.create(id, tokens.sha256(raw), java.time.OffsetDateTime.now().plusHours(1));
        return new Cookie("29harf_staff", raw);
    }

    private String challengeFor(String email, String password) throws Exception {
        JsonNode body = loginRaw(email, password);
        assertThat(body.path("twoFactorRequired").asBoolean()).isTrue();
        return body.path("challenge").asText();
    }

    private String twoFactorStatus(Cookie session) throws Exception {
        return mvc.perform(get("/api/v1/admin/auth/2fa").cookie(session)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
    }

    private long seed(String email, String password, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode(password));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        return id;
    }

    private MockHttpServletRequestBuilder postJson(String url, Cookie session, Object body) throws Exception {
        return post(url).cookie(session, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private MockHttpServletRequestBuilder loginRequest(String email, String password) throws Exception {
        return post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password)));
    }

    private MockHttpServletRequestBuilder secondStep(String challenge, String code) throws Exception {
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("challenge", challenge);
        body.put("code", code);
        return post("/api/v1/admin/auth/login/2fa").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private JsonNode loginRaw(String email, String password) throws Exception {
        return json.readTree(mvc.perform(loginRequest(email, password)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }

    private Cookie login(String email, String password) throws Exception {
        MvcResult result = mvc.perform(loginRequest(email, password)).andExpect(status().isOk()).andReturn();
        return new Cookie("29harf_staff", cookieValue(result, "29harf_staff"));
    }

    private Cookie csrf() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private String cookieValue(MvcResult result, String name) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotBlank();
        int start = setCookie.indexOf(name + "=") + name.length() + 1;
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }
}
