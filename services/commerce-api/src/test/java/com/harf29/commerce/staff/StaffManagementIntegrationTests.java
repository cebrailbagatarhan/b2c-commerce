package com.harf29.commerce.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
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
import org.springframework.security.crypto.password.PasswordEncoder;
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
class StaffManagementIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String ADMIN_EMAIL = "root-admin@example.test";
    static final String ADMIN_PASSWORD = "RootAdminStrongPass-123";
    static final String CSRF = "staff-management-csrf-token";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> ADMIN_EMAIL);
        registry.add("staff.bootstrap-password", () -> ADMIN_PASSWORD);
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_staffmgmt");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired StaffBootstrapSeeder bootstrapSeeder;
    @Autowired StaffProperties staffProperties;

    @BeforeEach
    void reset() {
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from staff_accounts where normalized_email <> ?", ADMIN_EMAIL);
        jdbc.update("update staff_accounts set status='ACTIVE', must_change_password=false where normalized_email = ?", ADMIN_EMAIL);
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("""
            insert into staff_account_roles(staff_account_id, role)
            select id, r from staff_accounts, unnest(array['ADMIN','MANAGEMENT']) r
            where normalized_email = ? on conflict do nothing
            """, ADMIN_EMAIL);
        jdbc.update("""
            delete from staff_account_roles
            where role not in ('ADMIN','MANAGEMENT')
              and staff_account_id = (select id from staff_accounts where normalized_email = ?)
            """, ADMIN_EMAIL);
    }

    @Test
    void bootstrapSeederDoesNotReAddRolesButBreakGlassResetRestoresAuditsAndRevokes() throws Exception {
        long id = jdbc.queryForObject("select id from staff_accounts where normalized_email = ?", Long.class, ADMIN_EMAIL);
        jdbc.update("delete from staff_account_roles where staff_account_id = ? and role = 'MANAGEMENT'", id);
        bootstrapSeeder.run();
        assertThat(jdbc.queryForList("select role from staff_account_roles where staff_account_id = ?",
            String.class, id)).containsExactly("ADMIN");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events", Long.class)).isZero();

        Cookie session = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        jdbc.update("update staff_accounts set password_hash = ?, status = 'DISABLED' where id = ?",
            passwordEncoder.encode("SomethingElseEntirely-9"), id);
        staffProperties.setBootstrapResetExistingPassword(true);
        try {
            bootstrapSeeder.run();
            assertThat(passwordEncoder.matches(ADMIN_PASSWORD, jdbc.queryForObject(
                "select password_hash from staff_accounts where id = ?", String.class, id))).isTrue();
            assertThat(jdbc.queryForObject("select status from staff_accounts where id = ?", String.class, id))
                .isEqualTo("ACTIVE");
            assertThat(jdbc.queryForList("select role from staff_account_roles where staff_account_id = ?",
                String.class, id)).contains("ADMIN", "MANAGEMENT");
            assertThat(jdbc.queryForObject(
                "select count(*) from staff_audit_events where action = 'STAFF_BOOTSTRAP_RESET'", Long.class))
                .isEqualTo(1L);
            assertThat(jdbc.queryForObject(
                "select count(*) from staff_sessions where staff_account_id = ? and revoked_at is null", Long.class, id))
                .isZero();
            // Idempotent while the password already matches: no further audit rows.
            bootstrapSeeder.run();
            assertThat(jdbc.queryForObject(
                "select count(*) from staff_audit_events where action = 'STAFF_BOOTSTRAP_RESET'", Long.class))
                .isEqualTo(1L);
        } finally {
            staffProperties.setBootstrapResetExistingPassword(false);
        }
        assertThat(session).isNotNull();
    }

    @Test
    void nonAdminsAreForbiddenAndManagementMayReadAudit() throws Exception {
        seed("support@example.test", "SupportStrongPass-1", "SUPPORT");
        seed("manager@example.test", "ManagerStrongPass-1", "MANAGEMENT");
        Cookie support = login("support@example.test", "SupportStrongPass-1");
        Cookie manager = login("manager@example.test", "ManagerStrongPass-1");
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);

        for (Cookie c : List.of(support, manager)) {
            mvc.perform(get("/api/v1/admin/staff").cookie(c)).andExpect(status().isForbidden());
            mvc.perform(get("/api/v1/admin/staff/1").cookie(c)).andExpect(status().isForbidden());
            mvc.perform(postJson("/api/v1/admin/staff", c, Map.of(
                "email", "x@example.test", "roles", List.of("SUPPORT"), "password", "LongEnoughPass-1"
            ))).andExpect(status().isForbidden());
            mvc.perform(postJson("/api/v1/admin/staff/1/deactivate", c, Map.of())).andExpect(status().isForbidden());
            mvc.perform(postJson("/api/v1/admin/staff/1/reset-password", c, Map.of())).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/admin/audit-events").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/audit-events").cookie(manager)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/audit-events").cookie(admin)).andExpect(status().isOk());
        // Anonymous callers never reach the controllers.
        mvc.perform(get("/api/v1/admin/staff")).andExpect(status().isUnauthorized());
        // Mutations without a CSRF token are rejected.
        mvc.perform(post("/api/v1/admin/staff").cookie(admin).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
    }

    @Test
    void createdStaffMustChangePasswordBeforeUsingTheApi() throws Exception {
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        MvcResult created = mvc.perform(postJson("/api/v1/admin/staff", admin, Map.of(
            "email", "  New.Person@Example.Test ", "displayName", "Yeni Kişi",
            "roles", List.of("MANAGEMENT"), "password", "InitialTempPass-1"
        ))).andExpect(status().isCreated()).andReturn();
        JsonNode body = json.readTree(created.getResponse().getContentAsString());
        assertThat(body.get("email").asString()).isEqualTo("new.person@example.test");
        assertThat(body.get("mustChangePassword").asBoolean()).isTrue();
        assertThat(created.getResponse().getContentAsString()).doesNotContain("InitialTempPass").doesNotContain("$2");

        // Duplicate e-mail (case/space-insensitive) -> 409.
        mvc.perform(postJson("/api/v1/admin/staff", admin, Map.of(
            "email", "NEW.person@example.test", "roles", List.of("SUPPORT"), "password", "AnotherLongPass-1"
        ))).andExpect(status().isConflict());
        // Weak password -> 400.
        mvc.perform(postJson("/api/v1/admin/staff", admin, Map.of(
            "email", "weak@example.test", "roles", List.of("SUPPORT"), "password", "short"
        ))).andExpect(status().isBadRequest());

        MvcResult loginResult = loginRaw("new.person@example.test", "InitialTempPass-1");
        Cookie fresh = new Cookie("29harf_staff", cookieValue(loginResult, "29harf_staff"));
        assertThat(json.readTree(loginResult.getResponse().getContentAsString()).get("mustChangePassword").asBoolean()).isTrue();

        mvc.perform(get("/api/v1/admin/auth/me").cookie(fresh)).andExpect(status().isOk());
        MvcResult blocked = mvc.perform(get("/api/v1/admin/audit-events").cookie(fresh))
            .andExpect(status().isForbidden()).andReturn();
        assertThat(blocked.getResponse().getContentAsString()).contains("PASSWORD_CHANGE_REQUIRED");

        mvc.perform(postJson("/api/v1/admin/auth/password", fresh, Map.of(
            "currentPassword", "wrong-password-xx", "newPassword", "BrandNewPassword-2"
        ))).andExpect(status().isBadRequest());
        mvc.perform(postJson("/api/v1/admin/auth/password", fresh, Map.of(
            "currentPassword", "InitialTempPass-1", "newPassword", "short"
        ))).andExpect(status().isBadRequest());
        mvc.perform(postJson("/api/v1/admin/auth/password", fresh, Map.of(
            "currentPassword", "InitialTempPass-1", "newPassword", "InitialTempPass-1"
        ))).andExpect(status().isBadRequest());

        // A second session of the same account must be revoked by the change.
        Cookie other = login("new.person@example.test", "InitialTempPass-1");
        mvc.perform(postJson("/api/v1/admin/auth/password", fresh, Map.of(
            "currentPassword", "InitialTempPass-1", "newPassword", "BrandNewPassword-2"
        ))).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/admin/audit-events").cookie(fresh)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/auth/me").cookie(other)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", "new.person@example.test", "password", "InitialTempPass-1"))))
            .andExpect(status().isUnauthorized());
        Cookie relogin = login("new.person@example.test", "BrandNewPassword-2");
        JsonNode me = json.readTree(mvc.perform(get("/api/v1/admin/auth/me").cookie(relogin))
            .andReturn().getResponse().getContentAsString());
        assertThat(me.get("mustChangePassword").asBoolean()).isFalse();
    }

    @Test
    void updateRolesChecksVersionAndAudits() throws Exception {
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        long id = createViaApi(admin, "editor@example.test", List.of("CONTENT"));
        JsonNode view = detail(admin, id);
        long version = view.get("version").asLong();

        mvc.perform(patchJson("/api/v1/admin/staff/" + id, admin, Map.of(
            "displayName", "Editör", "roles", List.of("CONTENT", "SUPPORT"), "version", version
        ))).andExpect(status().isOk());
        // Same (now stale) version again -> 409.
        mvc.perform(patchJson("/api/v1/admin/staff/" + id, admin, Map.of(
            "displayName", "Editör 2", "roles", List.of("CONTENT"), "version", version
        ))).andExpect(status().isConflict());
        mvc.perform(patchJson("/api/v1/admin/staff/" + id, admin, Map.of(
            "roles", List.of("NOPE"), "version", version + 1
        ))).andExpect(status().isBadRequest());
        mvc.perform(patchJson("/api/v1/admin/staff/" + id, admin, Map.of(
            "roles", List.of(), "version", version + 1
        ))).andExpect(status().isBadRequest());

        assertThat(jdbc.queryForList("select role from staff_account_roles where staff_account_id=? order by role", String.class, id))
            .containsExactly("CONTENT", "SUPPORT");
        Map<String, Object> row = jdbc.queryForMap(
            "select metadata::text as m, staff_account_id from staff_audit_events where action='STAFF_ACCOUNT_UPDATE' and target_key=?",
            Long.toString(id));
        assertThat(row.get("m").toString()).contains("rolesBefore").contains("rolesAfter").contains("displayName");
        assertThat(((Number) row.get("staff_account_id")).longValue()).isEqualTo(adminId());
    }

    @Test
    void selfProtectionGuardsAndMissingTargets() throws Exception {
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        long self = adminId();
        mvc.perform(postJson("/api/v1/admin/staff/" + self + "/deactivate", admin, Map.of())).andExpect(status().isConflict());
        mvc.perform(postJson("/api/v1/admin/staff/" + self + "/reset-password", admin, Map.of())).andExpect(status().isConflict());
        long version = detail(admin, self).get("version").asLong();
        mvc.perform(patchJson("/api/v1/admin/staff/" + self, admin, Map.of(
            "roles", List.of("MANAGEMENT"), "version", version
        ))).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/admin/staff/999999").cookie(admin)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select status from staff_accounts where id=?", String.class, self)).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForList("select role from staff_account_roles where staff_account_id=?", String.class, self)).contains("ADMIN");
    }

    @Test
    void concurrentMutualDeactivationNeverLeavesZeroActiveAdmins() throws Exception {
        for (int round = 0; round < 4; round++) {
            jdbc.update("delete from staff_sessions");
            jdbc.update("delete from staff_accounts where normalized_email <> ?", ADMIN_EMAIL);
            jdbc.update("update staff_accounts set status='ACTIVE' where normalized_email = ?", ADMIN_EMAIL);
            long a = adminId();
            long b = seed("second-admin@example.test", "SecondAdminPass-12", "ADMIN");
            Cookie ca = login(ADMIN_EMAIL, ADMIN_PASSWORD);
            Cookie cb = login("second-admin@example.test", "SecondAdminPass-12");

            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            Future<Integer> f1 = pool.submit(() -> { start.await(); return statusOf(postJson("/api/v1/admin/staff/" + b + "/deactivate", ca, Map.of())); });
            Future<Integer> f2 = pool.submit(() -> { start.await(); return statusOf(postJson("/api/v1/admin/staff/" + a + "/deactivate", cb, Map.of())); });
            start.countDown();
            List<Integer> results = new ArrayList<>(List.of(f1.get(), f2.get()));
            pool.shutdown();

            assertThat(results.stream().filter(s -> s == 200).count()).isEqualTo(1);
            assertThat(results.stream().filter(s -> s == 200).count() + results.stream().filter(s -> s == 409 || s == 401).count()).isEqualTo(2);
            Long activeAdmins = jdbc.queryForObject("""
                select count(*) from staff_accounts s
                where s.status='ACTIVE' and exists (select 1 from staff_account_roles r where r.staff_account_id=s.id and r.role='ADMIN')
                """, Long.class);
            assertThat(activeAdmins).isEqualTo(1);
        }
    }

    @Test
    void concurrentMutualAdminRoleRemovalKeepsOneAdmin() throws Exception {
        long a = adminId();
        long b = seed("second-admin@example.test", "SecondAdminPass-12", "ADMIN");
        Cookie ca = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        Cookie cb = login("second-admin@example.test", "SecondAdminPass-12");
        long va = detail(ca, a).get("version").asLong();
        long vb = detail(ca, b).get("version").asLong();

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        // A removes ADMIN from B while B removes ADMIN from A -- only one may win.
        Future<Integer> f1 = pool.submit(() -> { start.await(); return statusOf(patchJson("/api/v1/admin/staff/" + b, ca, Map.of("roles", List.of("SUPPORT"), "version", vb))); });
        Future<Integer> f2 = pool.submit(() -> { start.await(); return statusOf(patchJson("/api/v1/admin/staff/" + a, cb, Map.of("roles", List.of("SUPPORT"), "version", va))); });
        start.countDown();
        List<Integer> results = List.of(f1.get(), f2.get());
        pool.shutdown();
        assertThat(results.stream().filter(s -> s == 200).count()).isEqualTo(1);
        Long admins = jdbc.queryForObject("select count(*) from staff_account_roles where role='ADMIN'", Long.class);
        assertThat(admins).isEqualTo(1);
    }

    @Test
    void deactivationRevokesSessionsImmediatelyAndReactivationRestoresLogin() throws Exception {
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        long id = seed("worker@example.test", "WorkerStrongPass-1", "WAREHOUSE");
        Cookie one = login("worker@example.test", "WorkerStrongPass-1");
        Cookie two = login("worker@example.test", "WorkerStrongPass-1");
        mvc.perform(get("/api/v1/admin/auth/me").cookie(one)).andExpect(status().isOk());

        mvc.perform(postJson("/api/v1/admin/staff/" + id + "/deactivate", admin, Map.of()))
            .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/auth/me").cookie(one)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/auth/me").cookie(two)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject(
            "select count(*) from staff_sessions where staff_account_id=? and revoked_at is null", Long.class, id)).isZero();
        mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", "worker@example.test", "password", "WorkerStrongPass-1"))))
            .andExpect(status().isUnauthorized());

        mvc.perform(postJson("/api/v1/admin/staff/" + id + "/reactivate", admin, Map.of())).andExpect(status().isOk());
        Cookie again = login("worker@example.test", "WorkerStrongPass-1");
        mvc.perform(get("/api/v1/admin/auth/me").cookie(again)).andExpect(status().isOk());
    }

    @Test
    void adminPasswordResetIssuesOneTimeTemporaryPasswordAndRevokesSessions() throws Exception {
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        long id = seed("forgetful@example.test", "OldStrongPass-123", "SUPPORT");
        Cookie old = login("forgetful@example.test", "OldStrongPass-123");

        MvcResult result = mvc.perform(postJson("/api/v1/admin/staff/" + id + "/reset-password", admin, Map.of()))
            .andExpect(status().isOk()).andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        String temporary = body.get("temporaryPassword").asString();
        assertThat(temporary).hasSizeGreaterThanOrEqualTo(16);
        assertThat(body.get("staff").get("mustChangePassword").asBoolean()).isTrue();
        // The temporary password is shown only once: neither detail nor list expose it.
        assertThat(mvc.perform(get("/api/v1/admin/staff/" + id).cookie(admin)).andReturn().getResponse().getContentAsString())
            .doesNotContain(temporary);

        mvc.perform(get("/api/v1/admin/auth/me").cookie(old)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", "forgetful@example.test", "password", "OldStrongPass-123"))))
            .andExpect(status().isUnauthorized());
        MvcResult relogin = loginRaw("forgetful@example.test", temporary);
        assertThat(json.readTree(relogin.getResponse().getContentAsString()).get("mustChangePassword").asBoolean()).isTrue();

        String audit = jdbc.queryForObject(
            "select metadata::text from staff_audit_events where action='STAFF_PASSWORD_RESET' and target_key=?",
            String.class, Long.toString(id));
        assertThat(audit).doesNotContain(temporary).contains("sessionsRevoked");
    }

    @Test
    void auditRowsNeverContainSecretsAndViewerFilters() throws Exception {
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        long id = createViaApi(admin, "audited@example.test", List.of("SUPPORT"));
        mvc.perform(postJson("/api/v1/admin/staff/" + id + "/reset-password", admin, Map.of())).andExpect(status().isOk());
        mvc.perform(postJson("/api/v1/admin/staff/" + id + "/deactivate", admin, Map.of())).andExpect(status().isOk());

        List<String> metadata = jdbc.queryForList("select metadata::text from staff_audit_events", String.class);
        assertThat(metadata).isNotEmpty();
        for (String m : metadata) {
            assertThat(m).doesNotContain("InitialTempPass").doesNotContain("$2a$").doesNotContain("$2b$").doesNotContain("password_hash");
        }
        assertThat(jdbc.queryForList("select action from staff_audit_events where target_key=? order by id", String.class, Long.toString(id)))
            .containsExactly("STAFF_ACCOUNT_CREATE", "STAFF_PASSWORD_RESET", "STAFF_ACCOUNT_DEACTIVATE");

        // Other features' events appear too; plant a secret-looking key to prove redaction.
        jdbc.update("""
            insert into staff_audit_events(staff_account_id, action, target_type, target_key, metadata, created_at)
            values (?, 'CATALOG_PRODUCT_UPDATE', 'CATALOG_PRODUCT', '77',
                    '{"fields":["name"],"apiToken":"leak-me"}'::jsonb, '2026-01-15T22:30:00Z')
            """, adminId());

        assertThat(audit(admin, "")).extracting(n -> n.get("action").asString()).contains("CATALOG_PRODUCT_UPDATE", "STAFF_ACCOUNT_CREATE");
        assertThat(audit(admin, "action=staff_account")).hasSize(2);
        assertThat(audit(admin, "action=CATALOG")).hasSize(1);
        assertThat(audit(admin, "targetType=catalog_product")).hasSize(1);
        assertThat(audit(admin, "actorId=" + adminId())).hasSizeGreaterThanOrEqualTo(4);
        assertThat(audit(admin, "actor=ROOT-ADMIN")).hasSizeGreaterThanOrEqualTo(4);
        assertThat(audit(admin, "actor=nobody-here")).isEmpty();
        String raw = mvc.perform(get("/api/v1/admin/audit-events?action=CATALOG").cookie(admin)).andReturn().getResponse().getContentAsString();
        assertThat(raw).doesNotContain("leak-me").contains("fields");

        // 2026-01-15T22:30Z is 2026-01-16 01:30 in Europe/Istanbul (UTC+3).
        assertThat(audit(admin, "from=2026-01-16&to=2026-01-16&action=CATALOG")).hasSize(1);
        assertThat(audit(admin, "from=2026-01-15&to=2026-01-15&action=CATALOG")).isEmpty();
        assertThat(audit(admin, "from=2026-01-17&action=CATALOG")).isEmpty();
        mvc.perform(get("/api/v1/admin/audit-events?from=2026-02-01&to=2026-01-01").cookie(admin)).andExpect(status().isBadRequest());

        JsonNode paged = json.readTree(mvc.perform(get("/api/v1/admin/audit-events?size=2&page=1").cookie(admin))
            .andReturn().getResponse().getContentAsString());
        assertThat(paged.get("items")).hasSize(2);
        assertThat(paged.get("total").asLong()).isGreaterThan(2);
    }

    @Test
    void listFiltersByStatusRoleAndSearch() throws Exception {
        Cookie admin = login(ADMIN_EMAIL, ADMIN_PASSWORD);
        seed("alpha.support@example.test", "AlphaStrongPass-1", "SUPPORT");
        long disabled = seed("beta.warehouse@example.test", "BetaStrongPass-12", "WAREHOUSE");
        jdbc.update("update staff_accounts set status='DISABLED' where id=?", disabled);
        assertThat(staffList(admin, "role=SUPPORT")).extracting(n -> n.get("email").asString()).containsExactly("alpha.support@example.test");
        assertThat(staffList(admin, "status=DISABLED")).extracting(n -> n.get("email").asString()).containsExactly("beta.warehouse@example.test");
        assertThat(staffList(admin, "q=ALPHA")).hasSize(1);
        assertThat(staffList(admin, "q=%25")).isEmpty();
        assertThat(staffList(admin, "")).hasSize(3);
        mvc.perform(get("/api/v1/admin/staff?status=BOGUS").cookie(admin)).andExpect(status().isBadRequest());
    }

    // ---- helpers ---------------------------------------------------------

    private List<JsonNode> audit(Cookie admin, String query) throws Exception {
        JsonNode body = json.readTree(mvc.perform(get("/api/v1/admin/audit-events?size=100&" + query).cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<JsonNode> out = new ArrayList<>();
        body.get("items").forEach(out::add);
        return out;
    }

    private List<JsonNode> staffList(Cookie admin, String query) throws Exception {
        JsonNode body = json.readTree(mvc.perform(get("/api/v1/admin/staff?size=100&" + query).cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<JsonNode> out = new ArrayList<>();
        body.get("items").forEach(out::add);
        return out;
    }

    private JsonNode detail(Cookie admin, long id) throws Exception {
        return json.readTree(mvc.perform(get("/api/v1/admin/staff/" + id).cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private long createViaApi(Cookie admin, String email, List<String> roles) throws Exception {
        MvcResult r = mvc.perform(postJson("/api/v1/admin/staff", admin, Map.of(
            "email", email, "roles", roles, "password", "InitialTempPass-1"
        ))).andExpect(status().isCreated()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("id").asLong();
    }

    private long adminId() {
        return jdbc.queryForObject("select id from staff_accounts where normalized_email=?", Long.class, ADMIN_EMAIL);
    }

    private long seed(String email, String password, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode(password));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        return id;
    }

    private int statusOf(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder postJson(String url, Cookie session, Object body) throws Exception {
        return post(url).cookie(session, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder patchJson(String url, Cookie session, Object body) throws Exception {
        return patch(url).cookie(session, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private Cookie login(String email, String password) throws Exception {
        return new Cookie("29harf_staff", cookieValue(loginRaw(email, password), "29harf_staff"));
    }

    private MvcResult loginRaw(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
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
