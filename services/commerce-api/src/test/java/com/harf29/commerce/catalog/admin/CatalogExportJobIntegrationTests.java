package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 6. tur: background SKU export jobs (V42) and the direct-download threshold. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CatalogExportJobIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String CSRF = "export-job-csrf-token";
    static final String ROOT = "job-root@example.test";
    static final String ROOT_PASSWORD = "JobRootStrongPass-123";
    static final String STAFF_PASSWORD = "JobStaffPass-123";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> ROOT);
        registry.add("staff.bootstrap-password", () -> ROOT_PASSWORD);
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_expjob");
        registry.add("notification.worker-enabled", () -> "false");
        registry.add("catalog.export.max-skus", () -> "300");
        registry.add("catalog.export.sync-max-skus", () -> "50");
        registry.add("catalog.export.async.worker-enabled", () -> "false"); // the tests drive the worker by hand
        registry.add("catalog.export.async.max-file-bytes", () -> "30000");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired CatalogExportJobWorker worker;
    @Autowired CatalogExportJobService service;

    private int seq;

    @BeforeEach
    void reset() {
        jdbc.update("delete from catalog_export_jobs");
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from staff_account_roles where staff_account_id in (select id from staff_accounts where normalized_email <> ?)", ROOT);
        jdbc.update("delete from staff_accounts where normalized_email <> ?", ROOT);
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("insert into catalog_categories(slug, name) values ('genel', 'Genel')");
        seq = 0;
    }

    @Test
    void directDownloadStopsAtTheThresholdWithoutAnyBytesOrAudit() throws Exception {
        long product = product("esik", "=HYPERLINK(\"http://x.example\")");
        skus(product, 51, "THR");
        Cookie admin = login(ROOT, ROOT_PASSWORD);

        var refused = mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv").cookie(admin))
            .andExpect(status().isConflict()).andReturn().getResponse();
        assertThat(refused.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("THR-0001");
        assertThat(refused.getErrorMessage()).contains("51").contains("Arka planda");
        assertThat(count("select count(*) from staff_audit_events where action = 'CATALOG_SKU_EXPORT'")).isZero();

        // A filtered result under the threshold still streams in the request and is audited as SYNC.
        mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv&q=THR-0001").cookie(admin)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject(
            "select metadata->>'mode' from staff_audit_events where action = 'CATALOG_SKU_EXPORT'", String.class)).isEqualTo("SYNC");
    }

    @Test
    void jobLifecycleQueuedProgressDoneDownloadAuditedAndFormulaSafe() throws Exception {
        long product = product("job-urun", "=HYPERLINK(\"http://x.example\")");
        skus(product, 55, "JOB");
        sku(product, "0012345", "0086900000012", 1);
        Cookie content = login(seed("job-content@example.test", "CONTENT"));

        JsonNode queued = send(post("/api/v1/admin/catalog/skus/export-jobs"), content, Map.of("format", "csv"), 202);
        String id = queued.path("id").asString();
        assertThat(queued.path("status").asString()).isEqualTo("PENDING");
        assertThat(queued.path("totalRows").asLong()).isEqualTo(56);
        assertThat(queued.path("downloadable").asBoolean()).isFalse();
        assertThat(queued.path("mine").asBoolean()).isTrue();

        // The same request while it is active returns the same job instead of a duplicate.
        assertThat(send(post("/api/v1/admin/catalog/skus/export-jobs"), content, Map.of("format", "csv"), 202).path("id").asString()).isEqualTo(id);
        assertThat(count("select count(*) from catalog_export_jobs")).isEqualTo(1);

        // Not ready yet.
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(content)).andExpect(status().isConflict());

        assertThat(worker.runOnce()).isEqualTo(1);
        JsonNode done = getJson("/api/v1/admin/catalog/skus/export-jobs/" + id, content);
        assertThat(done.path("status").asString()).isEqualTo("DONE");
        assertThat(done.path("progressPercent").asInt()).isEqualTo(100);
        assertThat(done.path("processedRows").asLong()).isEqualTo(56);
        assertThat(done.path("downloadable").asBoolean()).isTrue();
        assertThat(done.path("fileName").asString()).endsWith(".csv");
        assertThat(done.path("expiresAt").asString()).isNotBlank();

        var response = mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(content))
            .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentType()).startsWith("text/csv");
        assertThat(response.getHeader("Content-Disposition")).contains("attachment").contains(".csv");
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).startsWith("﻿\"Ürün ID\";\"SKU ID\";\"Ürün adı\"");
        assertThat(body.split("\r\n")).hasSize(1 + 56);
        assertThat(body).contains("\"0012345\"").contains("\"0086900000012\"");
        assertThat(body).contains("\"'=HYPERLINK(\"\"http://x.example\"\")\"").doesNotContain(";\"=HYPERLINK");

        assertThat(count("select download_count from catalog_export_jobs")).isEqualTo(1);
        assertThat(count("select count(*) from staff_audit_events where action = 'CATALOG_SKU_EXPORT_JOB_REQUEST'")).isEqualTo(1);
        Map<String, Object> audit = jdbc.queryForMap(
            "select metadata::text as metadata from staff_audit_events where action = 'CATALOG_SKU_EXPORT'");
        assertThat(audit.get("metadata").toString()).contains("\"mode\": \"ASYNC\"").contains(id).contains("\"rows\": 56");

        // No second job to do; the finished one is listed.
        assertThat(worker.runOnce()).isZero();
        assertThat(getJson("/api/v1/admin/catalog/skus/export-jobs", content)).hasSize(1);
    }

    @Test
    void xlsxJobKeepsCodesAsTextAndNeverWritesFormulas() throws Exception {
        long product = product("job-xlsx", "=1+1");
        skus(product, 52, "XLS");
        sku(product, "0001234", "00000012345670", 1);
        Cookie admin = login(ROOT, ROOT_PASSWORD);

        String id = send(post("/api/v1/admin/catalog/skus/export-jobs"), admin, Map.of("format", "xlsx"), 202).path("id").asString();
        assertThat(worker.runOnce()).isEqualTo(1);
        byte[] file = mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        Map<String, String> parts = unzip(file);
        String sheet = parts.get("xl/worksheets/sheet1.xml");
        assertThat(sheet).contains("<t xml:space=\"preserve\">0001234</t>").contains("<t xml:space=\"preserve\">=1+1</t>");
        assertThat(sheet).doesNotContain("<f>").doesNotContain("<f ");
    }

    @Test
    void rolesOwnershipAndLimitsAreEnforcedByTheBackend() throws Exception {
        long product = product("rol-urun", "Rol ürünü");
        skus(product, 60, "ROL");
        Cookie support = login(seed("job-support@example.test", "SUPPORT"));
        Cookie ayse = login(seed("job-ayse@example.test", "CONTENT"));
        Cookie can = login(seed("job-can@example.test", "MANAGEMENT"));
        Cookie admin = login(ROOT, ROOT_PASSWORD);

        send(post("/api/v1/admin/catalog/skus/export-jobs"), support, Map.of("format", "csv"), 403);
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/catalog/skus/export-jobs").cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
                .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content("{\"format\":\"csv\"}"))
            .andExpect(status().isUnauthorized());
        send(post("/api/v1/admin/catalog/skus/export-jobs"), ayse, Map.of("format", "pdf"), 400);
        send(post("/api/v1/admin/catalog/skus/export-jobs"), ayse, Map.of("format", "csv", "quality", "NOPE"), 400);
        // CSRF is required.
        mvc.perform(post("/api/v1/admin/catalog/skus/export-jobs").cookie(ayse).contentType(MediaType.APPLICATION_JSON).content("{\"format\":\"csv\"}"))
            .andExpect(status().isForbidden());

        String id = send(post("/api/v1/admin/catalog/skus/export-jobs"), ayse, Map.of("format", "csv"), 202).path("id").asString();
        assertThat(worker.runOnce()).isEqualTo(1);

        // Somebody else's job does not exist for another (non-admin) staff member; an ADMIN may see and fetch it.
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id).cookie(can)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(can)).andExpect(status().isNotFound());
        assertThat(getJson("/api/v1/admin/catalog/skus/export-jobs", can)).isEmpty();
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(admin)).andExpect(status().isOk());
        assertThat(getJson("/api/v1/admin/catalog/skus/export-jobs/" + id, admin).path("mine").asBoolean()).isFalse();
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + UUID.randomUUID()).cookie(ayse)).andExpect(status().isNotFound());

        // At most two active jobs per person.
        send(post("/api/v1/admin/catalog/skus/export-jobs"), can, Map.of("format", "csv"), 202);
        send(post("/api/v1/admin/catalog/skus/export-jobs"), can, Map.of("format", "xlsx"), 202);
        send(post("/api/v1/admin/catalog/skus/export-jobs"), can, Map.of("format", "csv", "q", "ROL-00"), 429);
    }

    @Test
    void jobAboveTheOverallLimitIsRefusedBeforeAnythingIsStored() throws Exception {
        long product = product("cok-buyuk", "Çok büyük");
        skus(product, 301, "OVR");
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        send(post("/api/v1/admin/catalog/skus/export-jobs"), admin, Map.of("format", "csv"), 422);
        assertThat(count("select count(*) from catalog_export_jobs")).isZero();
        assertThat(count("select count(*) from staff_audit_events where action = 'CATALOG_SKU_EXPORT_JOB_REQUEST'")).isZero();
    }

    @Test
    void oversizedFileFailsWithAClearMessageAndStoresNothing() throws Exception {
        long product = product("buyuk-dosya", "Büyük dosya");
        skus(product, 200, "BIG"); // ~45 KB of CSV, over the 30000 byte test cap
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        String id = send(post("/api/v1/admin/catalog/skus/export-jobs"), admin, Map.of("format", "csv"), 202).path("id").asString();

        assertThat(worker.runOnce()).isEqualTo(1);
        JsonNode failed = getJson("/api/v1/admin/catalog/skus/export-jobs/" + id, admin);
        assertThat(failed.path("status").asString()).isEqualTo("FAILED");
        assertThat(failed.path("error").asString()).contains("MB sınırını aştı");
        assertThat(failed.path("downloadable").asBoolean()).isFalse();
        assertThat(count("select count(*) from catalog_export_files")).isZero();
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(admin)).andExpect(status().isConflict());
        assertThat(worker.runOnce()).isZero(); // a permanent failure is not retried
    }

    @Test
    void expiredFilesAreNeverServedAndTheWorkerDeletesTheirBytes() throws Exception {
        long product = product("sureli", "Süreli");
        skus(product, 55, "EXP");
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        String id = send(post("/api/v1/admin/catalog/skus/export-jobs"), admin, Map.of("format", "csv"), 202).path("id").asString();
        worker.runOnce();
        assertThat(count("select count(*) from catalog_export_files")).isEqualTo(1);

        jdbc.update("update catalog_export_jobs set expires_at = now() - interval '1 minute'");
        // Even before the cleanup ran, the lapsed file is not served.
        JsonNode lapsed = getJson("/api/v1/admin/catalog/skus/export-jobs/" + id, admin);
        assertThat(lapsed.path("status").asString()).isEqualTo("EXPIRED");
        assertThat(lapsed.path("downloadable").asBoolean()).isFalse();
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(admin)).andExpect(status().isGone());

        worker.runOnce();
        assertThat(count("select count(*) from catalog_export_files")).isZero();
        assertThat(jdbc.queryForObject("select status from catalog_export_jobs", String.class)).isEqualTo("EXPIRED");
        mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(admin)).andExpect(status().isGone());
    }

    @Test
    void aLostLeaseHandsTheJobToAnotherWorkerAndTheStaleWorkerCannotFinishIt() throws Exception {
        long product = product("kira", "Kira");
        skus(product, 55, "LSE");
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        send(post("/api/v1/admin/catalog/skus/export-jobs"), admin, Map.of("format", "csv"), 202);

        var first = service.claim("worker-a").orElseThrow();
        assertThat(first.attempts()).isEqualTo(1);
        assertThat(service.claim("worker-b")).isEmpty(); // leased: not available to others

        jdbc.update("update catalog_export_jobs set lease_expires_at = now() - interval '1 second'");
        var second = service.claim("worker-b").orElseThrow();
        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.attempts()).isEqualTo(2);

        Path file = Files.createTempFile("lease-test-", ".csv");
        try {
            Files.writeString(file, "x");
            assertThatThrownBy(() -> service.finish(first, file, 1, "x.csv", "text/csv"))
                .isInstanceOf(CatalogExportJobService.LeaseLostException.class);
            assertThat(count("select count(*) from catalog_export_files")).isZero(); // the file insert rolled back
            assertThatThrownBy(() -> service.progress(first, 5, null)).isInstanceOf(CatalogExportJobService.LeaseLostException.class);
            service.finish(second, file, 1, "x.csv", "text/csv");
        } finally {
            Files.deleteIfExists(file);
        }
        assertThat(jdbc.queryForObject("select status from catalog_export_jobs", String.class)).isEqualTo("DONE");
    }

    @Test
    void aJobThatKeepsKillingItsWorkerEndsFailedInsteadOfLoopingForever() throws Exception {
        long product = product("dongu", "Döngü");
        skus(product, 55, "LOP");
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        String id = send(post("/api/v1/admin/catalog/skus/export-jobs"), admin, Map.of("format", "csv"), 202).path("id").asString();

        jdbc.update("update catalog_export_jobs set attempts = ?", CatalogExportJobService.MAX_ATTEMPTS);
        assertThat(service.claim("worker-x")).isEmpty();
        JsonNode failed = getJson("/api/v1/admin/catalog/skus/export-jobs/" + id, admin);
        assertThat(failed.path("status").asString()).isEqualTo("FAILED");
        assertThat(failed.path("error").asString()).contains("yarıda kesildi");
    }

    // ---- fixtures and http helpers ---------------------------------------------------------

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private long product(String slug, String name) {
        int n = ++seq;
        Long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active, publication_status, published_at, source_revision)
            values (?, ?, ?, 'Açıklama', true, 'PUBLISHED', now(), 1) returning id
            """, Long.class, "ERP-J-" + n, slug, name);
        jdbc.update("insert into catalog_product_categories(product_id, category_id, is_primary) select ?, id, true from catalog_categories where slug = 'genel'", id);
        return id;
    }

    private long sku(long productId, String code, String barcode, int stock) {
        int n = ++seq;
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, ?, ?, 'AD', 'TRY', 20, 10, ?, true, 1) returning id
            """, Long.class, productId, "ERP-JS-" + n, code, "v-" + n, barcode, stock);
    }

    private void skus(long productId, int count, String prefix) {
        int base = seq;
        seq += count;
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            select ?, 'ERP-JSB-' || ? || '-' || g, ? || '-' || lpad(g::text, 4, '0'), 'v-' || g, '8691' || lpad((? + g)::text, 9, '0'),
                   'AD', 'TRY', 20, 10, 5, true, 1
            from generate_series(1, ?) g
            """, productId, prefix, prefix, base, count);
    }

    private String seed(String email, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode(STAFF_PASSWORD));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        return email;
    }

    private JsonNode getJson(String url, Cookie who) throws Exception {
        return json.readTree(mvc.perform(get(url).cookie(who)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode send(MockHttpServletRequestBuilder builder, Cookie who, Object body, int expected) throws Exception {
        String content = mvc.perform(builder.cookie(who).cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
                .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return content.isBlank() ? json.createObjectNode() : json.readTree(content);
    }

    private Cookie login(String email) throws Exception {
        return login(email, STAFF_PASSWORD);
    }

    private Cookie login(String email, String password) throws Exception {
        String setCookie = mvc.perform(post("/api/v1/admin/auth/login")
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF)).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn().getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }

    private static Map<String, String> unzip(byte[] file) throws Exception {
        Map<String, String> parts = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                parts.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return parts;
    }
}
