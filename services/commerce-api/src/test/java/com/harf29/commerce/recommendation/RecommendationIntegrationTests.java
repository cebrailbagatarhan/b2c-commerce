package com.harf29.commerce.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.staff.StaffService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Aggregation SQL, k-anonymity threshold, refund and visibility rules, hidden pairs and admin controls (N23). */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RecommendationIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "recs@example.test");
        registry.add("staff.bootstrap-password", () -> "Recommendations-1234");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
    }

    static final String CSRF = "recommendation-csrf-123456789";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired StaffService staffService;
    @Autowired RecommendationService service;
    @Autowired RecommendationProperties properties;

    long staff;
    int seq;
    List<Long> accounts = new ArrayList<>();

    @BeforeEach
    void seed() {
        for (String t : List.of("catalog_copurchase_pairs", "catalog_copurchase_hidden_pairs", "catalog_copurchase_runs",
            "payment_refund_lines", "payment_refunds", "commerce_order_lines", "commerce_orders", "checkout_drafts",
            "commerce_cart_items", "commerce_carts", "customer_accounts", "catalog_product_links", "catalog_skus",
            "catalog_product_categories", "catalog_products")) {
            jdbc.update("delete from " + t);
        }
        jdbc.update("delete from staff_audit_events where action like 'RECOMMENDATION_%'");
        jdbc.update("update catalog_copurchase_settings set shelf_enabled = true where id = 1");
        staff = jdbc.queryForObject("select id from staff_accounts where normalized_email='recs@example.test'", Long.class);
        setRoles("ADMIN", "MANAGEMENT");
        accounts.clear();
        for (int i = 1; i <= 4; i++) accounts.add(account("buyer" + i));
        properties.setMinSupport(3);
    }

    @AfterEach
    void restore() {
        setRoles("ADMIN", "MANAGEMENT");
        properties.setMinSupport(3);
        properties.setMaxOrderProducts(30);
        properties.setPerProductLimit(20);
        properties.setMinConfidence(0);
    }

    @Test
    void pairNeedsThreeDistinctOrdersAndThreeDistinctAccounts() throws Exception {
        long main = visible("main");
        long three = visible("three");   // 3 orders, 3 accounts -> exposed
        long two = visible("two");       // 2 orders -> hidden by threshold
        long oneBuyer = visible("one-buyer"); // 3 orders but a single account -> not anonymous enough

        order(accounts.get(0), "PAID", "UNFULFILLED", main, three, two, oneBuyer);
        order(accounts.get(1), "PAID", "UNFULFILLED", main, three, two);
        order(accounts.get(2), "PAID", "UNFULFILLED", main, three);
        order(accounts.get(3), "PAID", "UNFULFILLED", oneBuyer);
        order(accounts.get(0), "PAID", "UNFULFILLED", main, oneBuyer);
        order(accounts.get(0), "PAID", "UNFULFILLED", main, oneBuyer);

        service.recompute(null, "SCHEDULED");

        assertThat(shelf("main-main")).containsExactly("p-three");
        assertThat(shelf("p-three")).containsExactly("main-main");
        assertThat(shelf("p-two")).isEmpty();
        // Stored rows never fall under the floor, and carry no order or account identifiers.
        assertThat(count("catalog_copurchase_pairs where support_orders < 3 or support_accounts < 3")).isZero();
        assertThat(jdbc.queryForList("select column_name from information_schema.columns where table_name = 'catalog_copurchase_pairs'", String.class))
            .containsExactlyInAnyOrder("product_id", "related_product_id", "support_orders", "support_accounts", "computed_at",
                "confidence", "lift", "score");
    }

    @Test
    void configuredThresholdCannotGoBelowThree() {
        properties.setMinSupport(1);
        assertThat(properties.getMinSupport()).isEqualTo(3);
        long a = visible("a");
        long b = visible("b");
        order(accounts.get(0), "PAID", "UNFULFILLED", a, b);
        order(accounts.get(1), "PAID", "UNFULFILLED", a, b);
        service.recompute(null, "SCHEDULED");
        assertThat(count("catalog_copurchase_pairs")).isZero();
        properties.setMinSupport(4);
        order(accounts.get(2), "PAID", "UNFULFILLED", a, b);
        service.recompute(null, "SCHEDULED");
        assertThat(count("catalog_copurchase_pairs")).isZero(); // 3 orders, threshold raised to 4
        order(accounts.get(3), "PAID", "UNFULFILLED", a, b);
        service.recompute(null, "SCHEDULED");
        assertThat(count("catalog_copurchase_pairs")).isEqualTo(2);
    }

    @Test
    void onlyPaidNonCancelledOrdersCount() {
        long a = visible("a");
        long b = visible("b");
        order(accounts.get(0), "PAID", "UNFULFILLED", a, b);
        order(accounts.get(1), "PAID", "DELIVERED", a, b);
        order(accounts.get(2), "PAID", "CANCELLED", a, b);
        order(accounts.get(3), "AWAITING_PAYMENT", "UNFULFILLED", a, b);
        order(accounts.get(3), "EXPIRED", "UNFULFILLED", a, b);
        service.recompute(null, "SCHEDULED");
        assertThat(count("catalog_copurchase_pairs")).isZero();
        order(accounts.get(2), "PAID", "SHIPPED", a, b);
        service.recompute(null, "SCHEDULED");
        assertThat(shelf("p-a")).containsExactly("p-b");
    }

    @Test
    void fullyRefundedLinesAreExcludedButPartialAndFailedRefundsAreNot() {
        long a = visible("a");
        long b = visible("b");
        long o1 = order(accounts.get(0), "PAID", "UNFULFILLED", a, b);
        order(accounts.get(1), "PAID", "UNFULFILLED", a, b);
        long o3 = order(accounts.get(2), "PAID", "UNFULFILLED", a, b);
        service.recompute(null, "SCHEDULED");
        assertThat(shelf("p-a")).containsExactly("p-b");

        // Partial refund (quantity 2 of 3) does not remove the line; a FAILED refund counts as not refunded.
        jdbc.update("update commerce_order_lines set quantity = 3 where order_id = ? and line_no = 2", o1);
        refund(o1, 2, "2", "SUCCEEDED", false);
        refund(o3, 2, "1", "FAILED", false);
        service.recompute(null, "SCHEDULED");
        assertThat(shelf("p-a")).containsExactly("p-b");

        // Complete the refund of order 1's line: that order no longer counts for the pair.
        refund(o1, 2, "1", "SUBMITTED", false);
        service.recompute(null, "SCHEDULED");
        assertThat(shelf("p-a")).isEmpty();
        assertThat(count("catalog_copurchase_pairs")).isZero();
    }

    @Test
    void shelfShowsOnlyPublishedVisiblePricedInStockProductsAndLeavesOutCuratedAndSelf() throws Exception {
        long main = visible("main");
        long good = visible("good");
        long draft = product("draft", true, "DRAFT");
        sku(draft, "draft", "10.00", 5);
        long inactive = product("inactive", false, "PUBLISHED");
        sku(inactive, "inactive", "10.00", 5);
        long soldOut = product("soldout", true, "PUBLISHED");
        sku(soldOut, "soldout", "10.00", 0);
        long unpriced = product("unpriced", true, "PUBLISHED");
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency, vat_rate, public_price,
                stock_quantity, is_active, source_revision, source_kind)
            values (?, ?, ?, 'v', 'AD', 'TRY', 20, null, 5, true, 1, 'ADMIN')
            """, unpriced, "ERP-" + UUID.randomUUID(), "unpriced-" + UUID.randomUUID());
        long curated = visible("curated");
        for (int i = 0; i < 3; i++) {
            order(accounts.get(i), "PAID", "UNFULFILLED", main, good, draft, inactive, soldOut, unpriced, curated);
        }
        jdbc.update("insert into catalog_product_links(product_id, linked_product_id, link_type, position) values (?, ?, 'COMPLEMENTARY', 1)",
            main, curated);
        service.recompute(null, "SCHEDULED");

        // All candidates are stored (visibility is judged at read time), only the right one is returned.
        assertThat(count("catalog_copurchase_pairs where product_id = " + main)).isEqualTo(6);
        assertThat(publicShelf("main-main")).isEqualTo(List.of("p-good"));
        jsonNoCounts("main-main");

        // The product leaves the shelf the moment it sells out and returns when restocked.
        jdbc.update("update catalog_skus set stock_quantity = 0 where product_id = ?", good);
        assertThat(publicShelf("main-main")).isEmpty();
        jdbc.update("update catalog_skus set stock_quantity = 4 where product_id = ?", good);
        assertThat(publicShelf("main-main")).isEqualTo(List.of("p-good"));
        // Unknown slug and malformed slug.
        assertThat(publicShelf("nope")).isEmpty();
        mvc.perform(get("/api/v1/catalog/products/Bad_Slug/also-bought")).andExpect(status().isBadRequest());
    }

    /** Best-seller B shares 4 orders with A, niche C shares 3. Raw support would put B first. */
    private void bestSellerScenario(long a, long b, long c, long f1, long f2) {
        for (int i = 0; i < 4; i++) order(accounts.get(i), "PAID", "UNFULFILLED", a, b);
        for (int i = 0; i < 3; i++) order(accounts.get(i), "PAID", "UNFULFILLED", a, c);
        for (int i = 0; i < 20; i++) order(accounts.get(i % 4), "PAID", "UNFULFILLED", b, i % 2 == 0 ? f1 : f2);
    }

    @Test
    void bestSellerDoesNotDominateWhenRankedByLiftTimesConfidence() {
        long a = visible("a");
        long b = visible("best");
        long c = visible("niche");
        bestSellerScenario(a, b, c, visible("f1"), visible("f2"));
        service.recompute(null, "SCHEDULED");

        // support(a,best)=4 > support(a,niche)=3, yet the niche pair has far higher lift.
        assertThat(jdbc.queryForObject("select support_orders from catalog_copurchase_pairs where product_id = ? and related_product_id = ?",
            Integer.class, a, b)).isEqualTo(4);
        assertThat(shelf("p-a")).containsExactly("p-niche", "p-best");

        // N=27 basket orders, orders(a)=7, orders(best)=24, orders(niche)=3.
        var best = jdbc.queryForMap("select confidence, lift, score from catalog_copurchase_pairs where product_id = ? and related_product_id = ?", a, b);
        assertThat((BigDecimal) best.get("confidence")).isEqualByComparingTo("0.571429");
        assertThat((BigDecimal) best.get("lift")).isEqualByComparingTo("0.642857");
        var niche = jdbc.queryForMap("select confidence, lift, score from catalog_copurchase_pairs where product_id = ? and related_product_id = ?", a, c);
        assertThat((BigDecimal) niche.get("confidence")).isEqualByComparingTo("0.428571");
        assertThat((BigDecimal) niche.get("lift")).isEqualByComparingTo("3.857143");
        assertThat((BigDecimal) niche.get("score")).isGreaterThan((BigDecimal) best.get("score"));
    }

    @Test
    void minimumConfidenceDropsWeakPairsButNeverTouchesTheKFloor() {
        long a = visible("a");
        long b = visible("best");
        long c = visible("niche");
        bestSellerScenario(a, b, c, visible("f1"), visible("f2"));
        properties.setMinConfidence(0.5);
        service.recompute(null, "SCHEDULED");
        assertThat(shelf("p-a")).containsExactly("p-best");   // niche confidence 0.43 < 0.5
        properties.setMinConfidence(0);
        service.recompute(null, "SCHEDULED");
        assertThat(shelf("p-a")).containsExactly("p-niche", "p-best");
        properties.setMinConfidence(7);
        assertThat(properties.getMinConfidence()).isEqualTo(1.0);
        properties.setMinConfidence(-1);
        assertThat(properties.getMinConfidence()).isZero();
    }

    @Test
    void extremeLiftCannotBypassTheAnonymityFloor() {
        long a = visible("a");
        long rare = visible("rare");
        long common = visible("common");
        // a+rare in only 2 orders: lift is enormous (rare appears nowhere else) but the pair is below k=3.
        order(accounts.get(0), "PAID", "UNFULFILLED", a, rare);
        order(accounts.get(1), "PAID", "UNFULFILLED", a, rare);
        // a+common in 3 orders from 3 accounts passes.
        for (int i = 0; i < 3; i++) order(accounts.get(i), "PAID", "UNFULFILLED", a, common);
        // 3 orders of a+oneBuyer from a single account: passes the order floor, fails the account floor.
        long oneBuyer = visible("onebuyer");
        for (int i = 0; i < 3; i++) order(accounts.get(3), "PAID", "UNFULFILLED", a, oneBuyer);
        service.recompute(null, "SCHEDULED");
        assertThat(shelf("p-a")).containsExactly("p-common");
        assertThat(count("catalog_copurchase_pairs where support_orders < 3 or support_accounts < 3")).isZero();
        assertThat(count("catalog_copurchase_pairs where product_id = " + a + " and related_product_id in (" + rare + "," + oneBuyer + ")")).isZero();
    }

    @Test
    void recomputeIsIdempotentAndRecordsRuns() {
        long a = visible("a");
        long b = visible("b");
        long c = visible("c");
        for (int i = 0; i < 3; i++) order(accounts.get(i), "PAID", "UNFULFILLED", a, b, c);
        var first = service.recompute(null, "SCHEDULED");
        List<Map<String, Object>> before = jdbc.queryForList(
            "select product_id, related_product_id, support_orders, support_accounts from catalog_copurchase_pairs order by 1, 2");
        var second = service.recompute(null, "SCHEDULED");
        List<Map<String, Object>> after = jdbc.queryForList(
            "select product_id, related_product_id, support_orders, support_accounts from catalog_copurchase_pairs order by 1, 2");
        assertThat(after).isEqualTo(before).hasSize(6);
        assertThat(first.pairsWritten()).isEqualTo(6);
        assertThat(first.ordersConsidered()).isEqualTo(3);
        assertThat(second.status()).isEqualTo("SUCCEEDED");
        assertThat(count("catalog_copurchase_runs")).isEqualTo(2);

        // Orders vanishing from the window shrinks the table on the next run (no stale pairs).
        jdbc.update("update commerce_orders set paid_at = now() - interval '400 days' where id in (select id from commerce_orders limit 1)");
        service.recompute(null, "SCHEDULED");
        assertThat(count("catalog_copurchase_pairs")).isZero();
    }

    @Test
    void hugeOrdersAreSkippedAndPerProductLimitApplies() {
        properties.setMaxOrderProducts(3);
        long a = visible("a");
        long b = visible("b");
        long c = visible("c");
        long d = visible("d");
        for (int i = 0; i < 3; i++) order(accounts.get(i), "PAID", "UNFULFILLED", a, b, c, d); // 4 products > 3
        service.recompute(null, "SCHEDULED");
        assertThat(count("catalog_copurchase_pairs")).isZero();
        properties.setMaxOrderProducts(30);
        properties.setPerProductLimit(2);
        service.recompute(null, "SCHEDULED");
        assertThat(count("catalog_copurchase_pairs where product_id = " + a)).isEqualTo(2);
        properties.setPerProductLimit(20);
    }

    @Test
    void adminCanHidePairAuditedAndSurvivesRecomputeAndCanDisableShelf() throws Exception {
        long a = visible("a");
        long b = visible("b");
        long c = visible("c");
        for (int i = 0; i < 3; i++) order(accounts.get(i), "PAID", "UNFULFILLED", a, b, c);
        service.recompute(null, "SCHEDULED");
        assertThat(publicShelf("p-a")).containsExactlyInAnyOrder("p-b", "p-c");

        // Roles: only ADMIN / MANAGEMENT.
        for (String role : List.of("SUPPORT", "CONTENT", "WAREHOUSE")) {
            setRoles(role);
            mvc.perform(get("/api/v1/admin/recommendations").cookie(session())).andExpect(status().isForbidden());
            mvc.perform(post("/api/v1/admin/recommendations/recompute").cookie(session(), csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF))
                .andExpect(status().isForbidden());
            hide(b, a, true).andExpect(status().isForbidden());
        }
        setRoles("MANAGEMENT");

        hide(b, a, true).andExpect(status().isOk()); // reversed order: the pair is unordered
        assertThat(publicShelf("p-a")).containsExactly("p-c");
        assertThat(publicShelf("p-b")).containsExactly("p-c");
        hide(a, b, true).andExpect(status().isOk()); // idempotent: no second audit row
        assertThat(count("staff_audit_events where action = 'RECOMMENDATION_PAIR_HIDE'")).isEqualTo(1);
        hide(a, a, true).andExpect(status().isBadRequest());
        hide(a, 999_999L, true).andExpect(status().isNotFound());

        JsonNode pairs = body(mvc.perform(get("/api/v1/admin/recommendations/pairs").cookie(session())).andExpect(status().isOk()));
        assertThat(pairs).hasSize(3);
        boolean foundHidden = false;
        for (JsonNode pair : pairs) {
            if (pair.path("hidden").asBoolean()) {
                foundHidden = true;
                assertThat(pair.path("supportOrders").asInt()).isEqualTo(3);
            }
        }
        assertThat(foundHidden).isTrue();
        assertThat(body(mvc.perform(get("/api/v1/admin/recommendations/pairs?q=zzzz").cookie(session())))).isEmpty();

        // A recompute keeps the hidden pair hidden.
        service.recompute(null, "SCHEDULED");
        assertThat(publicShelf("p-a")).containsExactly("p-c");
        hide(a, b, false).andExpect(status().isOk());
        assertThat(publicShelf("p-a")).containsExactlyInAnyOrder("p-b", "p-c");
        assertThat(count("staff_audit_events where action = 'RECOMMENDATION_PAIR_UNHIDE'")).isEqualTo(1);

        // Global switch.
        mvc.perform(put("/api/v1/admin/recommendations/settings").cookie(session(), csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"shelfEnabled\":false}")).andExpect(status().isOk());
        assertThat(publicShelf("p-a")).isEmpty();
        assertThat(count("staff_audit_events where action = 'RECOMMENDATION_SHELF_DISABLE'")).isEqualTo(1);
        mvc.perform(put("/api/v1/admin/recommendations/settings").cookie(session(), csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/admin/recommendations/settings").cookie(session(), csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"shelfEnabled\":true}")).andExpect(status().isOk());
        assertThat(publicShelf("p-a")).hasSize(2);
    }

    @Test
    void manualRecomputeIsAuditedAndOverviewReportsLastRun() throws Exception {
        long a = visible("a");
        long b = visible("b");
        for (int i = 0; i < 3; i++) order(accounts.get(i), "PAID", "UNFULFILLED", a, b);
        JsonNode before = body(mvc.perform(get("/api/v1/admin/recommendations").cookie(session())).andExpect(status().isOk()));
        assertThat(before.path("lastRun").isNull()).isTrue();
        assertThat(before.path("jobEnabled").asBoolean()).isFalse(); // scheduled job defaults to OFF
        assertThat(before.path("shelfEnabled").asBoolean()).isTrue();

        JsonNode run = body(mvc.perform(post("/api/v1/admin/recommendations/recompute").cookie(session(), csrf())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF)).andExpect(status().isOk()));
        assertThat(run.path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(run.path("trigger").asText()).isEqualTo("MANUAL");
        assertThat(run.path("pairsWritten").asInt()).isEqualTo(2);

        JsonNode after = body(mvc.perform(get("/api/v1/admin/recommendations").cookie(session())).andExpect(status().isOk()));
        assertThat(after.path("lastRun").path("ordersConsidered").asInt()).isEqualTo(3);
        assertThat(after.path("pairCount").asInt()).isEqualTo(2);
        assertThat(count("staff_audit_events where action = 'RECOMMENDATION_RECOMPUTE'")).isEqualTo(1);
    }

    @Test
    void scheduledJobDoesNothingWhileDisabled() {
        RecommendationJob job = new RecommendationJob(properties, service);
        assertThat(properties.isJobEnabled()).isFalse();
        job.run();
        assertThat(count("catalog_copurchase_runs")).isZero();
    }

    // ---- helpers -------------------------------------------------------------------------

    private List<String> shelf(String slug) {
        return service.shelf(slug).stream().map(item -> item.slug()).toList();
    }

    private List<String> publicShelf(String slug) throws Exception {
        JsonNode items = body(mvc.perform(get("/api/v1/catalog/products/" + slug + "/also-bought")).andExpect(status().isOk()));
        List<String> out = new ArrayList<>();
        items.forEach(item -> out.add(item.path("slug").asText()));
        return out;
    }

    /** The public payload is a plain product summary: no support counts, ids of orders or accounts. */
    private void jsonNoCounts(String slug) throws Exception {
        String raw = mvc.perform(get("/api/v1/catalog/products/" + slug + "/also-bought")).andReturn().getResponse().getContentAsString();
        assertThat(raw).doesNotContain("support").doesNotContain("order").doesNotContain("account");
    }

    private ResultActions hide(long a, long b, boolean hidden) throws Exception {
        return mvc.perform(put("/api/v1/admin/recommendations/pairs/" + a + "/" + b)
            .cookie(session(), csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":" + hidden + "}"));
    }

    private Cookie csrf() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }

    private Cookie session() {
        return new Cookie("29harf_staff",
            staffService.login("recs@example.test", "Recommendations-1234", "rec-tests").sessionToken());
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private long count(String fromAndWhere) {
        return jdbc.queryForObject("select count(*) from " + fromAndWhere, Long.class);
    }

    private void setRoles(String... roles) {
        jdbc.update("delete from staff_account_roles where staff_account_id = ?", staff);
        for (String role : roles) {
            jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", staff, role);
        }
    }

    private long account(String key) {
        return jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash, email_verified_at)
            values (?, ?, 'x', now()) returning id
            """, Long.class, key + "@example.test", key + "@example.test");
    }

    private long visible(String key) {
        long id = product(key, true, "PUBLISHED");
        sku(id, key, "25.00", 5);
        return id;
    }

    /** Slug is "main-main" for key "main" (kept distinct from other fixtures), "p-<key>" otherwise. */
    private long product(String key, boolean active, String publication) {
        String slug = key.equals("main") ? "main-main" : "p-" + key;
        long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active,
                publication_status, published_at, source_revision, source_kind)
            values (?, ?, ?, 'x', ?, ?, case when ? = 'PUBLISHED' then now() - interval '1 minute' else null end, 1, 'ADMIN')
            returning id
            """, Long.class, "ERP-" + UUID.randomUUID(), slug, "Ürün " + key, active, publication, publication);
        jdbc.update("insert into catalog_categories(slug,name,is_active) values ('rec-cat','Rec',true) on conflict(slug) do nothing");
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, is_primary, sort_order)
            select ?, id, true, 0 from catalog_categories where slug = 'rec-cat'
            """, id);
        return id;
    }

    private long sku(long product, String code, String price, int stock) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision, source_kind)
            values (?, ?, ?, ?, 'AD', 'TRY', 20.00, ?::numeric, ?, true, 1, 'ADMIN') returning id
            """, Long.class, product, "ERP-" + code + "-" + UUID.randomUUID(), code + "-" + UUID.randomUUID(), code, price, stock);
    }

    /** One order whose lines are the first active SKU of each given product (quantity 1). Returns the order id. */
    private long order(long accountId, String status, String fulfilment, long... products) {
        int n = ++seq;
        Long cart = jdbc.query("select id from commerce_carts where customer_account_id = ?",
            (rs, i) -> rs.getLong(1), accountId).stream().findFirst().orElse(null);
        if (cart == null) {
            cart = jdbc.queryForObject("insert into commerce_carts(customer_account_id,status) values(?,'OPEN') returning id",
                Long.class, accountId);
        }
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id,cart_id,shipping_method,terms_version,terms_accepted_at,quote_fingerprint,quoted_grand_total,step,expires_at,closed_at)
            values(?,?,'STANDARD','t1',now(),repeat('d',64),100,'PAYMENT',now() + interval '15 minutes',now()) returning id
            """, Long.class, accountId, cart);
        Long id = jdbc.queryForObject("""
            insert into commerce_orders(order_key,account_id,checkout_draft_id,idempotency_key,status,fulfilment_status,currency,merchandise_gross,discount,shipping_gross,
              net_total,vat_total,grand_total,shipping_method,shipping_address_snapshot,billing_address_snapshot,terms_version,terms_accepted_at,quote_fingerprint,
              reservation_expires_at,paid_at)
            values(?,?,?,?,?,?,'TRY',100,0,0,100,0,100,'STANDARD','{}'::jsonb,'{}'::jsonb,'t1',now(),repeat('e',64),now() + interval '15 minutes',
                   case when ? = 'PAID' then now() else null end) returning id
            """, Long.class, "rec-order-" + n, accountId, draft, "idem-rec-" + n, status, fulfilment, status);
        int lineNo = 0;
        for (long product : products) {
            lineNo++;
            long skuId = jdbc.queryForObject("select id from catalog_skus where product_id = ? order by id limit 1", Long.class, product);
            jdbc.update("""
                insert into commerce_order_lines(order_id,line_no,sku_id,sku_code,product_slug,product_name,quantity,unit_gross,vat_rate,original_gross,discount,net,vat,gross)
                values(?,?,?,(select sku_code from catalog_skus where id = ?),'x','X',1,100,20,100,0,83.33,16.67,100)
                """, id, lineNo, skuId, skuId);
        }
        return id;
    }

    private void refund(long orderId, int lineNo, String qty, String status, boolean needsAttention) {
        int n = ++seq;
        Long refund = jdbc.queryForObject("""
            insert into payment_refunds(refund_key,idempotency_key,fingerprint,kind,order_id,amount,merchandise_amount,
                shipping_amount,currency,reason,status,needs_attention)
            values(?,?,repeat('a',64),'GOODWILL',?,10,10,0,'TRY','test',?,?) returning id
            """, Long.class, "rf-rec-" + n, "rf-rec-idem-" + n, orderId, status, needsAttention);
        jdbc.update("insert into payment_refund_lines(refund_id,order_id,line_no,quantity,amount) values (?,?,?,?,10)",
            refund, orderId, lineNo, new BigDecimal(qty));
    }
}
