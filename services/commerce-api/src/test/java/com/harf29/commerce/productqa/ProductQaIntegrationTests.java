package com.harf29.commerce.productqa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ProductQaIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    private static final String ADMIN_EMAIL = "qa-admin@example.test";
    private static final String ADMIN_PASSWORD = "Qa-Admin-Test-1234";
    private static final String CSRF = "product-qa-fixed-csrf-token-for-tests";
    private static final String LONG_Q = "Bu ürünün garanti süresi kaç yıl ve fatura ile birlikte mi geliyor?";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("account.login-max-attempts", () -> "100");
        registry.add("account.login-email-max-attempts", () -> "100");
        registry.add("account.register-max-attempts", () -> "100");
        registry.add("account.export-max-attempts", () -> "5");
        registry.add("staff.bootstrap-email", () -> ADMIN_EMAIL);
        registry.add("staff.bootstrap-password", () -> ADMIN_PASSWORD);
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("product-qa.max-questions-per-window", () -> "40");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ProductQaProperties properties;
    @Autowired ProductQaService service;

    long productId;

    @BeforeEach
    void clean() {
        jdbc.update("delete from product_questions");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_accounts where normalized_email <> ?", ADMIN_EMAIL);
        jdbc.update("delete from notification_outbox");
        jdbc.update("delete from customer_access_events");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        properties.setMaxPendingPerAccount(10);
        productId = product("p1", "PUBLISHED", true);
    }

    @AfterEach
    void resetLimits() {
        properties.setMaxQuestionsPerWindow(40);
        properties.setMaxPendingPerAccount(10);
    }

    @Test
    void submitRulesAndContentChecks() throws Exception {
        ask(null, "qa-product-p1", LONG_Q, "req-anon-0001").andExpect(status().isUnauthorized());

        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        JsonNode created = body(ask(alice, "qa-product-p1", LONG_Q, "req-aaaa-0001").andExpect(status().isCreated()));
        assertThat(created.path("status").asText()).isEqualTo("PENDING");
        assertThat(created.path("productSlug").asText()).isEqualTo("qa-product-p1");
        assertThat(jdbc.queryForObject("select asker_display from product_questions", String.class))
            .isEqualTo("A*** Y.");
        assertThat(created.toString()).doesNotContain("Ayşe").doesNotContain("alice@example.test");

        String[] bad = {
            "Kısa soru",
            "Detayları https://example.test/urun adresinde gördüm ama emin değilim",
            "Detayları www.ornek-site.com üzerinde gördüm, aynı mı acaba",
            "Bana ayse@example.test adresine cevap yazar mısınız lütfen",
            "Beni 0555 123 45 67 numarasından arayabilir misiniz lütfen",
            "x".repeat(1001),
            "!!!! ???? 12345 ....."
        };
        int n = 0;
        for (String text : bad) {
            JsonNode error = body(ask(alice, "qa-product-p1", text, "req-bad-000" + (n++)).andExpect(status().isBadRequest()));
            assertThat(error.path("error").asText()).isNotBlank();
        }
        ask(alice, "qa-product-p1", LONG_Q, "short").andExpect(status().isBadRequest());
        ask(alice, "no-such-product", LONG_Q, "req-nope-0001").andExpect(status().isNotFound());

        long draft = product("draft", "DRAFT", false);
        ask(alice, "qa-product-draft", LONG_Q, "req-draft-0001").andExpect(status().isNotFound());
        long future = product("future", "PUBLISHED", true);
        jdbc.update("update catalog_products set published_at = now() + interval '1 hour' where id = ?", future);
        ask(alice, "qa-product-future", LONG_Q, "req-future-001").andExpect(status().isNotFound());
        assertThat(draft).isNotEqualTo(future);

        // Same question twice on the same product (different request id) is refused.
        ask(alice, "qa-product-p1", LONG_Q, "req-dupe-0001").andExpect(status().isConflict());
        assertThat(count("select count(*) from product_questions")).isEqualTo(1);
    }

    @Test
    void unverifiedAccountsCannotAsk() throws Exception {
        String bob = customer("bob@example.test", "Bob Kaya");
        jdbc.update("update customer_accounts set email_verified_at = null where email = 'bob@example.test'");
        // The session filter already refuses unverified accounts ...
        ask(bob, "qa-product-p1", LONG_Q, "req-unver-0001").andExpect(status().isUnauthorized());
        // ... and the service refuses them too, should a session ever slip through.
        long bobId = jdbc.queryForObject("select id from customer_accounts where email = 'bob@example.test'", Long.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            service.ask(bobId, "127.0.0.1", "qa-product-p1", LONG_Q, "req-unver-0002"))
            .isInstanceOfSatisfying(ProductQaException.class,
                e -> assertThat(e.status()).isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN));
        assertThat(count("select count(*) from product_questions")).isZero();
    }

    @Test
    void submitIsIdempotentPerRequestId() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        JsonNode first = body(ask(alice, "qa-product-p1", LONG_Q, "req-idem-0001").andExpect(status().isCreated()));
        JsonNode again = body(ask(alice, "qa-product-p1", LONG_Q, "req-idem-0001").andExpect(status().isOk()));
        assertThat(again.path("key").asText()).isEqualTo(first.path("key").asText());
        assertThat(count("select count(*) from product_questions")).isEqualTo(1);
        // Same id with a different question is a client bug, not a silent overwrite.
        ask(alice, "qa-product-p1", LONG_Q + " Lütfen yanıtlayın.", "req-idem-0001").andExpect(status().isConflict());
        assertThat(count("select count(*) from product_questions")).isEqualTo(1);
    }

    @Test
    void rateLimitAndPendingCapApply() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        properties.setMaxQuestionsPerWindow(3);
        int created = 0;
        MvcResult limited = null;
        for (int i = 0; i < 6; i++) {
            MvcResult r = ask(alice, "qa-product-p1", LONG_Q + " Sürüm " + i, "req-rate-000" + i).andReturn();
            if (r.getResponse().getStatus() == 201) created++;
            if (r.getResponse().getStatus() == 429 && limited == null) limited = r;
        }
        assertThat(created).isEqualTo(3);
        assertThat(limited).isNotNull();
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();

        // A different account is not affected by Alice's account counter.
        String carol = customer("carol@example.test", "Can Er");
        properties.setMaxPendingPerAccount(1);
        ask(carol, "qa-product-p1", LONG_Q + " Carol bir", "req-carol-0001").andExpect(status().isCreated());
        ask(carol, "qa-product-p1", LONG_Q + " Carol iki", "req-carol-0002").andExpect(status().isConflict());
    }

    @Test
    void moderationStateMachineRolesAndAudit() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        long id = questionId(body(ask(alice, "qa-product-p1", LONG_Q, "req-mod-00001")));

        Cookie admin = staffLogin(ADMIN_EMAIL, ADMIN_PASSWORD);
        seedStaff("warehouse@example.test", "WAREHOUSE");
        Cookie warehouse = staffLogin("warehouse@example.test", "Staff-Pass-12345");
        mvc.perform(get("/api/v1/admin/product-questions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/product-questions").cookie(warehouse)).andExpect(status().isForbidden());
        mvc.perform(staffPost("/api/v1/admin/product-questions/" + id + "/publish", warehouse, Map.of()))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/product-questions/" + id + "/publish").cookie(admin))
            .andExpect(status().isForbidden()); // no CSRF token
        assertThat(statusOf(id)).isEqualTo("PENDING");

        for (String role : List.of("CONTENT", "SUPPORT", "MANAGEMENT")) {
            seedStaff(role.toLowerCase() + "@example.test", role);
            Cookie c = staffLogin(role.toLowerCase() + "@example.test", "Staff-Pass-12345");
            mvc.perform(get("/api/v1/admin/product-questions").cookie(c)).andExpect(status().isOk());
        }

        // Queue exposes moderation data but never the asker's identity.
        JsonNode queue = body(mvc.perform(get("/api/v1/admin/product-questions?status=PENDING&unanswered=true")
            .cookie(admin)).andExpect(status().isOk()));
        assertThat(queue.path("items").size()).isEqualTo(1);
        assertThat(queue.path("counts").path("PENDING").asInt()).isEqualTo(1);
        assertThat(queue.path("items").get(0).path("productId").asLong()).isEqualTo(productId);
        assertThat(queue.toString()).doesNotContain("alice@example.test").doesNotContain("Ayşe");

        // Not visible publicly until published; answering a pending question does not publish it.
        postStaff(admin, id, "answer", Map.of("answer", "Garanti süresi 2 yıldır, faturanız ppakette yer alır."))
            .andExpect(status().isOk());
        assertThat(statusOf(id)).isEqualTo("PENDING");
        assertThat(publicQuestions("qa-product-p1").path("items").size()).isZero();

        postStaff(admin, id, "reject", Map.of()).andExpect(status().isBadRequest());
        postStaff(admin, id, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, id, "publish", Map.of()).andExpect(status().isOk()); // idempotent
        assertThat(statusOf(id)).isEqualTo("PUBLISHED");
        postStaff(admin, id, "reject", Map.of("reason", "Uygunsuz")).andExpect(status().isConflict());

        JsonNode pub = publicQuestions("qa-product-p1");
        assertThat(pub.path("items").size()).isEqualTo(1);
        assertThat(pub.path("items").get(0).path("answer").path("author").asText()).isEqualTo("29 Harf AVM");

        // Editing an answer keeps the previous text in the audit trail.
        postStaff(admin, id, "answer", Map.of("answer", "Garanti süresi 3 yıldır.")).andExpect(status().isOk());
        assertThat(count("select count(*) from staff_audit_events where action = 'PRODUCT_QUESTION_ANSWERED'")).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            select metadata->>'previousAnswer' from staff_audit_events
            where action = 'PRODUCT_QUESTION_ANSWER_EDITED'
            """, String.class)).contains("2 yıldır");

        postStaff(admin, id, "hide", Map.of("reason", "Güncel değil")).andExpect(status().isOk());
        assertThat(publicQuestions("qa-product-p1").path("items").size()).isZero();
        postStaff(admin, id, "answer", Map.of("answer", "Yeni cevap burada.")).andExpect(status().isConflict());
        postStaff(admin, id, "publish", Map.of()).andExpect(status().isOk());
        assertThat(publicQuestions("qa-product-p1").path("items").size()).isEqualTo(1);

        // Rejection path: pending -> rejected is terminal, reason visible to the asker only.
        long rejected = questionId(body(ask(alice, "qa-product-p1", LONG_Q + " İkinci", "req-mod-00002")));
        postStaff(admin, rejected, "reject", Map.of("reason", "Ürünle ilgisiz")).andExpect(status().isOk());
        postStaff(admin, rejected, "publish", Map.of()).andExpect(status().isConflict());
        postStaff(admin, rejected, "answer", Map.of("answer", "Olmaz.")).andExpect(status().isConflict());
        postStaff(admin, 999999, "publish", Map.of()).andExpect(status().isNotFound());

        for (String action : List.of("PUBLISHED", "REJECTED", "HIDDEN", "ANSWERED", "ANSWER_EDITED")) {
            assertThat(count("select count(*) from staff_audit_events where action = 'PRODUCT_QUESTION_" + action + "'"))
                .as(action).isGreaterThanOrEqualTo(1);
        }
        // Idempotent re-publish did not add a second audit row for the same transition.
        assertThat(count("select count(*) from staff_audit_events where action = 'PRODUCT_QUESTION_PUBLISHED'")).isEqualTo(2);

        JsonNode mine = body(mvc.perform(get("/api/v1/account/product-questions").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()));
        assertThat(mine.toString()).contains("Ürünle ilgisiz");
    }

    @Test
    void publicListShowsOnlyPublishedForVisibleProductsWithMaskedNames() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        String bob = customer("bob@example.test", "Bob");
        String nameless = customer("noname@example.test", null);
        long a = questionId(body(ask(alice, "qa-product-p1", LONG_Q + " A", "req-pub-00001")));
        long b = questionId(body(ask(bob, "qa-product-p1", LONG_Q + " B", "req-pub-00002")));
        long c = questionId(body(ask(nameless, "qa-product-p1", LONG_Q + " C", "req-pub-00003")));
        long d = questionId(body(ask(alice, "qa-product-p1", LONG_Q + " D", "req-pub-00004")));
        long e = questionId(body(ask(alice, "qa-product-p1", LONG_Q + " E", "req-pub-00005")));
        Cookie admin = staffLogin(ADMIN_EMAIL, ADMIN_PASSWORD);

        postStaff(admin, a, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, b, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, c, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, e, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, e, "hide", Map.of()).andExpect(status().isOk());
        postStaff(admin, d, "reject", Map.of("reason", "Tekrar")).andExpect(status().isOk());
        postStaff(admin, b, "answer", Map.of("answer", "Evet, stoklarımızda mevcut.")).andExpect(status().isOk());

        JsonNode page = publicQuestions("qa-product-p1");
        assertThat(page.path("items").size()).isEqualTo(3);
        // Answered first.
        assertThat(page.path("items").get(0).path("answer").isNull()).isFalse();
        List<String> askers = page.path("items").valueStream().map(i -> i.path("askerDisplay").asText()).toList();
        assertThat(askers).containsExactlyInAnyOrder("A*** Y.", "B***", "Müşteri");
        String raw = page.toString();
        assertThat(raw).doesNotContain("@").doesNotContain("Ayşe").doesNotContain("Yılmaz").doesNotContain("accountId")
            .doesNotContain("email").doesNotContain("\"id\"").doesNotContain("Ürünle ilgisiz").doesNotContain("Tekrar");

        // Pagination.
        JsonNode first = publicQuestions("qa-product-p1", 0, 2);
        assertThat(first.path("items").size()).isEqualTo(2);
        assertThat(first.path("hasMore").asBoolean()).isTrue();
        assertThat(first.path("totalItems").asInt()).isEqualTo(3);
        JsonNode second = publicQuestions("qa-product-p1", 1, 2);
        assertThat(second.path("items").size()).isEqualTo(1);
        assertThat(second.path("hasMore").asBoolean()).isFalse();

        // Product becomes unpublished or scheduled in the future: list is gone (404), data kept.
        jdbc.update("update catalog_products set publication_status = 'DRAFT' where id = ?", productId);
        mvc.perform(get("/api/v1/catalog/products/qa-product-p1/questions")).andExpect(status().isNotFound());
        jdbc.update("update catalog_products set publication_status = 'PUBLISHED' where id = ?", productId);
        jdbc.update("update catalog_products set published_at = now() + interval '1 hour' where id = ?", productId);
        mvc.perform(get("/api/v1/catalog/products/qa-product-p1/questions")).andExpect(status().isNotFound());
        jdbc.update("update catalog_products set published_at = now() - interval '1 minute', is_active = false where id = ?", productId);
        mvc.perform(get("/api/v1/catalog/products/qa-product-p1/questions")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/catalog/products/unknown-product/questions")).andExpect(status().isNotFound());
    }

    @Test
    void myQuestionsAreOwnedByTheirAccount() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        String bob = customer("bob@example.test", "Bob Kaya");
        ask(alice, "qa-product-p1", LONG_Q + " Alice", "req-own-00001").andExpect(status().isCreated());
        ask(bob, "qa-product-p1", LONG_Q + " Bob", "req-own-00002").andExpect(status().isCreated());

        JsonNode mineAlice = body(mvc.perform(get("/api/v1/account/product-questions").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()));
        assertThat(mineAlice.path("items").size()).isEqualTo(1);
        assertThat(mineAlice.path("items").get(0).path("question").asText()).endsWith("Alice");
        assertThat(mineAlice.path("items").get(0).path("status").asText()).isEqualTo("PENDING");
        assertThat(mineAlice.toString()).doesNotContain("Bob");
        mvc.perform(get("/api/v1/account/product-questions")).andExpect(status().isUnauthorized());

        // Bob replaying Alice's request id creates his own question (ids are scoped per account).
        ask(bob, "qa-product-p1", LONG_Q + " Alice", "req-own-00001").andExpect(status().isCreated());
        assertThat(count("select count(*) from product_questions")).isEqualTo(3);
    }

    @Test
    void exportContainsOwnQuestionsAndDeletionAnonymizesPublishedOnes() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        String bob = customer("bob@example.test", "Bob Kaya");
        long published = questionId(body(ask(alice, "qa-product-p1", LONG_Q + " yayımlanan", "req-kvkk-00001")));
        long pending = questionId(body(ask(alice, "qa-product-p1", LONG_Q + " bekleyen", "req-kvkk-00002")));
        long bobs = questionId(body(ask(bob, "qa-product-p1", LONG_Q + " bobun", "req-kvkk-00003")));
        Cookie admin = staffLogin(ADMIN_EMAIL, ADMIN_PASSWORD);
        postStaff(admin, published, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, published, "answer", Map.of("answer", "Cevabımız burada.")).andExpect(status().isOk());
        assertThat(pending).isNotEqualTo(bobs);

        String export = mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode exported = json.readTree(export).path("productQuestions");
        assertThat(exported.size()).isEqualTo(2);
        assertThat(export).contains("yayımlanan", "bekleyen", "Cevabımız burada.").doesNotContain("bobun");

        mvc.perform(csrf(post("/api/v1/account/delete"), alice).content("{\"password\":\"StrongPass-123\"}"))
            .andExpect(status().isNoContent());

        // Published Q&A text stays, link and name are gone; never-published text is erased.
        assertThat(jdbc.queryForObject("select account_id is null from product_questions where id = ?", Boolean.class, published))
            .isTrue();
        assertThat(jdbc.queryForObject("select asker_display from product_questions where id = ?", String.class, published))
            .isEqualTo("Müşteri");
        assertThat(count("select count(*) from product_questions where id = " + pending)).isZero();
        assertThat(count("select count(*) from product_questions where id = " + bobs)).isEqualTo(1);
        JsonNode pub = publicQuestions("qa-product-p1");
        assertThat(pub.path("items").size()).isEqualTo(1);
        assertThat(pub.path("items").get(0).path("askerDisplay").asText()).isEqualTo("Müşteri");
        assertThat(pub.path("items").get(0).path("question").asText()).contains("yayımlanan");
    }

    // ---- helpers -------------------------------------------------------------------------

    private ResultActions ask(String session, String slug, String text, String requestId) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/v1/account/product-questions")
            .cookie(csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of(
                "productSlug", slug, "question", text, "clientRequestId", requestId)));
        if (session != null) request.cookie(sessionCookie(session));
        return mvc.perform(request);
    }

    private ResultActions postStaff(Cookie staff, long id, String action, Map<String, Object> payload) throws Exception {
        return mvc.perform(staffPost("/api/v1/admin/product-questions/" + id + "/" + action, staff, payload));
    }

    private MockHttpServletRequestBuilder staffPost(String url, Cookie staff, Map<String, Object> payload) throws Exception {
        return post(url).cookie(staff, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload));
    }

    private JsonNode publicQuestions(String slug) throws Exception {
        return publicQuestions(slug, 0, 10);
    }

    private JsonNode publicQuestions(String slug, int page, int size) throws Exception {
        return body(mvc.perform(get("/api/v1/catalog/products/" + slug + "/questions?page=" + page + "&size=" + size))
            .andExpect(status().isOk()));
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private long questionId(JsonNode view) {
        return jdbc.queryForObject("select id from product_questions where question_key = ?::uuid",
            Long.class, view.path("key").asText());
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("select status from product_questions where id = ?", String.class, id);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private long seedStaff(String email, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode("Staff-Pass-12345"));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        return id;
    }

    private Cookie staffLogin(String email, String password) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
        return new Cookie("29harf_staff", cookieValue(result, "29harf_staff"));
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private Cookie sessionCookie(String session) {
        return new Cookie("29harf_session", session);
    }

    private MockHttpServletRequestBuilder csrf(MockHttpServletRequestBuilder builder, String session) {
        return builder.cookie(sessionCookie(session), csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON);
    }

    private String customer(String email, String fullName) throws Exception {
        String password = "StrongPass-123";
        String credentials = json.writeValueAsString(Map.of("email", email, "password", password));
        MvcResult registered = mvc.perform(post("/api/v1/account/register").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isCreated()).andReturn();
        String token = json.readTree(registered.getResponse().getContentAsString()).path("testVerificationToken").asText();
        mvc.perform(post("/api/v1/account/verify-email").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("token", token)))).andExpect(status().isOk());
        MvcResult login = mvc.perform(post("/api/v1/account/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isOk()).andReturn();
        jdbc.update("update customer_accounts set full_name = ? where email = ?", fullName, email);
        return cookieValue(login, "29harf_session");
    }

    private String cookieValue(MvcResult result, String name) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotBlank();
        int start = setCookie.indexOf(name + "=") + name.length() + 1;
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }

    private long product(String key, String publication, boolean active) {
        return jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active,
                publication_status, published_at, source_revision, source_kind)
            values (?, ?, 'QA Product', 'x', ?, ?, case when ? = 'PUBLISHED' then now() - interval '1 minute' else null end, 1, 'ADMIN')
            returning id
            """, Long.class, "ERP-QA-" + key, "qa-product-" + key, active, publication, publication);
    }
}
