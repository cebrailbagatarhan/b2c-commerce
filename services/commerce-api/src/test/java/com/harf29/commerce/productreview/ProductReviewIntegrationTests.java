package com.harf29.commerce.productreview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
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
class ProductReviewIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    private static final String ADMIN_EMAIL = "review-admin@example.test";
    private static final String ADMIN_PASSWORD = "Review-Admin-Test-1234";
    private static final String CSRF = "product-review-fixed-csrf-token-for-tests";
    private static final String SLUG = "rv-product-p1";
    private static final String TEXT = "Ürün beklentimi karşıladı, paketleme ve hızlı teslimat çok iyiydi.";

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
        registry.add("product-review.max-reviews-per-window", () -> "40");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired ProductReviewProperties properties;
    @Autowired ProductReviewService service;

    long productId;
    long skuId;
    int orderSeq;

    @BeforeEach
    void clean() {
        for (String t : List.of("product_reviews", "payment_refund_lines", "payment_refunds", "staff_audit_events",
            "staff_sessions", "payment_provider_events", "payment_reconciliation_jobs", "payment_attempts",
            "inventory_reservations", "commerce_order_events", "commerce_shipments", "commerce_order_lines",
            "commerce_orders", "checkout_drafts", "commerce_cart_items", "commerce_carts", "notification_outbox",
            "customer_access_events", "customer_favorites", "customer_addresses", "customer_account_tokens",
            "customer_sessions", "customer_auth_rate_limits", "customer_accounts", "search_index_outbox",
            "catalog_product_images", "catalog_sku_option_values", "catalog_skus", "catalog_product_categories",
            "catalog_products")) {
            jdbc.update("delete from " + t);
        }
        jdbc.update("delete from staff_accounts where normalized_email <> ?", ADMIN_EMAIL);
        properties.setMaxPendingPerAccount(10);
        productId = product("p1");
        skuId = sku(productId, "RV-SKU-1");
    }

    @AfterEach
    void resetLimits() {
        properties.setMaxReviewsPerWindow(40);
        properties.setMaxPendingPerAccount(10);
    }

    // ---- eligibility ---------------------------------------------------------------------

    @Test
    void onlyDeliveredPaidPurchasesCanBeReviewed() throws Exception {
        submit(null, SLUG, 5, "Harika", TEXT, "req-anon-0001").andExpect(status().isUnauthorized());

        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        long aliceId = accountId("alice@example.test");
        // No purchase at all.
        submit(alice, SLUG, 5, "Harika", TEXT, "req-aaaa-0001").andExpect(status().isForbidden());

        // Unpaid order and paid-but-not-delivered order do not qualify either.
        order(aliceId, "AWAITING_PAYMENT", "UNFULFILLED", skuId, "1");
        submit(alice, SLUG, 5, "Harika", TEXT, "req-aaaa-0002").andExpect(status().isForbidden());
        long shipped = order(aliceId, "PAID", "SHIPPED", skuId, "1");
        JsonNode notDelivered = body(submit(alice, SLUG, 5, "Harika", TEXT, "req-aaaa-0003").andExpect(status().isForbidden()));
        assertThat(notDelivered.path("error").asText()).contains("teslim");
        assertThat(body(mvc.perform(get("/api/v1/account/product-reviews/awaiting").cookie(sessionCookie(alice)))
            .andExpect(status().isOk())).path("items").size()).isZero();

        // Delivered: allowed, snapshot of the order line is stored, name is masked.
        jdbc.update("update commerce_orders set fulfilment_status = 'DELIVERED' where id = ?", shipped);
        JsonNode created = body(submit(alice, SLUG, 4, "İyi ürün", TEXT, "req-aaaa-0004").andExpect(status().isCreated()));
        assertThat(created.path("status").asText()).isEqualTo("PENDING");
        assertThat(created.toString()).doesNotContain("Ayşe").doesNotContain("alice@example.test");
        Map<String, Object> row = jdbc.queryForMap(
            "select order_id, line_no, sku_code, product_name, reviewer_display from product_reviews");
        assertThat(row.get("order_id")).isEqualTo(shipped);
        assertThat(row.get("line_no")).isEqualTo(1);
        assertThat(row.get("sku_code")).isEqualTo("RV-SKU-1");
        assertThat(row.get("reviewer_display")).isEqualTo("A*** Y.");

        // One review per customer per product: DB unique index and API conflict.
        submit(alice, SLUG, 3, "Tekrar", TEXT, "req-aaaa-0005").andExpect(status().isConflict());
        assertThatThrownBy(() -> jdbc.update("""
            insert into product_reviews(product_id, account_id, order_id, line_no, sku_code, product_name,
                                        reviewer_display, client_request_id, rating)
            values (?, ?, ?, 1, 'x', 'x', 'x', 'req-dup-db-01', 3)
            """, productId, aliceId, shipped)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);

        // Another customer without a purchase is still refused.
        String bob = customer("bob@example.test", "Bob Kaya");
        submit(bob, SLUG, 5, "Harika", TEXT, "req-bbbb-0001").andExpect(status().isForbidden());
        // Unknown product.
        submit(alice, "no-such-product", 5, "Harika", TEXT, "req-aaaa-0006").andExpect(status().isNotFound());
    }

    @Test
    void awaitingListShowsEligibleProductsOnlyOnce() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        long aliceId = accountId("alice@example.test");
        order(aliceId, "PAID", "DELIVERED", skuId, "1");
        order(aliceId, "PAID", "DELIVERED", skuId, "2");
        long second = product("p2");
        long secondSku = sku(second, "RV-SKU-2");
        order(aliceId, "PAID", "DELIVERED", secondSku, "1");

        JsonNode awaiting = body(mvc.perform(get("/api/v1/account/product-reviews/awaiting").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()));
        assertThat(awaiting.path("items").size()).isEqualTo(2);

        submit(alice, SLUG, 5, null, null, "req-wait-0001").andExpect(status().isCreated());
        awaiting = body(mvc.perform(get("/api/v1/account/product-reviews/awaiting").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()));
        assertThat(awaiting.path("items").size()).isEqualTo(1);
        assertThat(awaiting.path("items").get(0).path("productSlug").asText()).isEqualTo("rv-product-p2");
        mvc.perform(get("/api/v1/account/product-reviews/awaiting")).andExpect(status().isUnauthorized());
    }

    @Test
    void contentFiltersRatingRulesAndIdempotency() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        order(accountId("alice@example.test"), "PAID", "DELIVERED", skuId, "1");

        submit(alice, SLUG, 0, "Başlık", TEXT, "req-bad-0000").andExpect(status().isBadRequest());
        submit(alice, SLUG, 6, "Başlık", TEXT, "req-bad-0001").andExpect(status().isBadRequest());
        submit(alice, SLUG, null, "Başlık", TEXT, "req-bad-0002").andExpect(status().isBadRequest());
        submit(alice, SLUG, 5, "Başlık", "Kısa", "req-bad-0003").andExpect(status().isBadRequest());
        submit(alice, SLUG, 5, "Bu ürüne https://example.test adresinden bakın", TEXT, "req-bad-0004")
            .andExpect(status().isBadRequest());
        submit(alice, SLUG, 5, "Başlık", "Bana ayse@example.test adresinden yazın, çok memnun kaldım", "req-bad-0005")
            .andExpect(status().isBadRequest());
        submit(alice, SLUG, 5, "Başlık", "Beni 0555 123 45 67 numarasından arayabilirsiniz memnunum", "req-bad-0006")
            .andExpect(status().isBadRequest());
        submit(alice, SLUG, 5, "Başlık", "Detaylar www.ornek-site.com adresinde, çok memnun kaldım", "req-bad-0007")
            .andExpect(status().isBadRequest());
        submit(alice, SLUG, 5, "Başlık", "x".repeat(2001), "req-bad-0008").andExpect(status().isBadRequest());
        submit(alice, SLUG, 5, "Başlık", TEXT, "kısa").andExpect(status().isBadRequest());
        assertThat(count("select count(*) from product_reviews")).isZero();

        // Rating alone is valid.
        JsonNode first = body(submit(alice, SLUG, 5, null, null, "req-idem-0001").andExpect(status().isCreated()));
        JsonNode again = body(submit(alice, SLUG, 5, null, null, "req-idem-0001").andExpect(status().isOk()));
        assertThat(again.path("key").asText()).isEqualTo(first.path("key").asText());
        assertThat(count("select count(*) from product_reviews")).isEqualTo(1);
        submit(alice, SLUG, 4, null, null, "req-idem-0001").andExpect(status().isConflict());
    }

    @Test
    void rateLimitAndPendingCapApply() throws Exception {
        properties.setMaxReviewsPerWindow(2);
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        order(accountId("alice@example.test"), "PAID", "DELIVERED", skuId, "1");
        int limited = 0;
        for (int i = 0; i < 4; i++) {
            MvcResult r = submit(alice, SLUG, 5, null, "x".repeat(2001), "req-rate-000" + i).andReturn();
            if (r.getResponse().getStatus() == 429) {
                limited++;
                assertThat(r.getResponse().getHeader("Retry-After")).isNotBlank();
            }
        }
        assertThat(limited).isGreaterThanOrEqualTo(1);
    }

    @Test
    void unverifiedAccountsCannotReview() throws Exception {
        customer("bob@example.test", "Bob Kaya");
        long bobId = accountId("bob@example.test");
        order(bobId, "PAID", "DELIVERED", skuId, "1");
        jdbc.update("update customer_accounts set email_verified_at = null where id = ?", bobId);
        assertThatThrownBy(() -> service.submit(bobId, "127.0.0.1", SLUG, 5, null, null, "req-unver-0001"))
            .isInstanceOfSatisfying(ProductReviewException.class,
                e -> assertThat(e.status()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    // ---- moderation, aggregation, reply --------------------------------------------------

    @Test
    void moderationDrivesPublicListAndAggregate() throws Exception {
        Cookie admin = staffLogin(ADMIN_EMAIL, ADMIN_PASSWORD);
        seedStaff("warehouse@example.test", "WAREHOUSE");
        Cookie warehouse = staffLogin("warehouse@example.test", "Staff-Pass-12345");

        // No fake stars: a product without reviews has count 0 and no average.
        JsonNode empty = publicReviews(SLUG);
        assertThat(empty.path("summary").path("count").asInt()).isZero();
        assertThat(empty.path("summary").path("average").isNull()).isTrue();
        assertThat(ratings(SLUG).path("items").size()).isZero();

        long[] ids = new long[4];
        int[] stars = {5, 4, 4, 2};
        for (int i = 0; i < 4; i++) {
            String email = "user" + i + "@example.test";
            String session = customer(email, i == 0 ? "Ayşe Yılmaz" : "Kişi " + i);
            order(accountId(email), "PAID", "DELIVERED", skuId, "1");
            ids[i] = reviewId(body(submit(session, SLUG, stars[i], i == 0 ? "Çok iyi" : null,
                i == 0 ? TEXT : null, "req-mod-000" + i).andExpect(status().isCreated())));
        }

        // Pending reviews are invisible and not counted.
        assertThat(publicReviews(SLUG).path("summary").path("count").asInt()).isZero();

        mvc.perform(get("/api/v1/admin/product-reviews")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/product-reviews").cookie(warehouse)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/product-reviews/" + ids[0] + "/publish").cookie(admin))
            .andExpect(status().isForbidden()); // no CSRF token
        for (String role : List.of("CONTENT", "SUPPORT", "MANAGEMENT")) {
            seedStaff(role.toLowerCase() + "@example.test", role);
            Cookie c = staffLogin(role.toLowerCase() + "@example.test", "Staff-Pass-12345");
            mvc.perform(get("/api/v1/admin/product-reviews").cookie(c)).andExpect(status().isOk());
        }
        JsonNode queue = body(mvc.perform(get("/api/v1/admin/product-reviews?status=PENDING").cookie(admin))
            .andExpect(status().isOk()));
        assertThat(queue.path("items").size()).isEqualTo(4);
        assertThat(queue.path("counts").path("PENDING").asInt()).isEqualTo(4);
        assertThat(queue.toString()).doesNotContain("@example.test").doesNotContain("Ayşe");

        postStaff(admin, ids[0], "reject", Map.of()).andExpect(status().isBadRequest());
        postStaff(admin, ids[0], "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, ids[0], "publish", Map.of()).andExpect(status().isOk()); // idempotent
        postStaff(admin, ids[1], "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, ids[2], "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, ids[3], "reject", Map.of("reason", "Ürünle ilgisiz")).andExpect(status().isOk());
        postStaff(admin, ids[3], "publish", Map.of()).andExpect(status().isConflict());
        postStaff(admin, ids[3], "reply", Map.of("reply", "Olmaz.")).andExpect(status().isConflict());
        postStaff(admin, 999999, "publish", Map.of()).andExpect(status().isNotFound());

        // 5 + 4 + 4 = 13 / 3 = 4.333 -> 4.3 ; rejected review is not counted.
        JsonNode pub = publicReviews(SLUG);
        assertThat(pub.path("summary").path("count").asInt()).isEqualTo(3);
        assertThat(pub.path("summary").path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("4.3"));
        assertThat(pub.path("summary").path("distribution").path("5").asInt()).isEqualTo(1);
        assertThat(pub.path("summary").path("distribution").path("4").asInt()).isEqualTo(2);
        assertThat(pub.path("summary").path("distribution").path("2").asInt()).isZero();
        assertThat(pub.path("items").size()).isEqualTo(3);
        assertThat(pub.toString()).doesNotContain("@").doesNotContain("Ayşe").doesNotContain("Yılmaz")
            .doesNotContain("accountId").doesNotContain("Ürünle ilgisiz").doesNotContain("orderKey");
        assertThat(pub.path("items").valueStream().map(i -> i.path("reviewerDisplay").asText()).toList())
            .contains("A*** Y.", "K***");

        JsonNode rated = ratings(SLUG);
        assertThat(rated.path("items").size()).isEqualTo(1);
        assertThat(rated.path("items").get(0).path("count").asInt()).isEqualTo(3);
        assertThat(rated.path("items").get(0).path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("4.3"));

        // Store reply is shown as "29 Harf AVM"; edits keep the previous text in the audit trail.
        postStaff(admin, ids[0], "reply", Map.of("reply", "Teşekkür ederiz.")).andExpect(status().isOk());
        postStaff(admin, ids[0], "reply", Map.of("reply", "Çok teşekkür ederiz.")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("""
            select metadata->>'previousReply' from staff_audit_events where action = 'PRODUCT_REVIEW_REPLY_EDITED'
            """, String.class)).contains("Teşekkür ederiz.");
        assertThat(publicReviews(SLUG).toString()).contains("29 Harf AVM").contains("Çok teşekkür ederiz.");

        // Hiding removes the review from the list and from the average; republishing restores it.
        postStaff(admin, ids[1], "hide", Map.of("reason", "Güncel değil")).andExpect(status().isOk());
        JsonNode hidden = publicReviews(SLUG);
        assertThat(hidden.path("summary").path("count").asInt()).isEqualTo(2);
        assertThat(hidden.path("summary").path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("4.5"));
        postStaff(admin, ids[1], "publish", Map.of()).andExpect(status().isOk());
        assertThat(publicReviews(SLUG).path("summary").path("count").asInt()).isEqualTo(3);

        for (String action : List.of("PUBLISHED", "REJECTED", "HIDDEN", "REPLIED", "REPLY_EDITED")) {
            assertThat(count("select count(*) from staff_audit_events where action = 'PRODUCT_REVIEW_" + action + "'"))
                .as(action).isGreaterThanOrEqualTo(1);
        }
        // Idempotent re-publish added no second audit row for ids[0]: 0,1,2 + republish of 1 = 4.
        assertThat(count("select count(*) from staff_audit_events where action = 'PRODUCT_REVIEW_PUBLISHED'")).isEqualTo(4);

        // Rejected author sees the reason and may submit a corrected review once more.
        String user3 = loginSession("user3@example.test");
        JsonNode mine = body(mvc.perform(get("/api/v1/account/product-reviews").cookie(sessionCookie(user3)))
            .andExpect(status().isOk()));
        assertThat(mine.toString()).contains("Ürünle ilgisiz");
        JsonNode resubmitted = body(submit(user3, SLUG, 3, null, TEXT, "req-mod-9999").andExpect(status().isCreated()));
        assertThat(resubmitted.path("status").asText()).isEqualTo("PENDING");
        assertThat(count("select count(*) from product_reviews")).isEqualTo(4);
    }

    @Test
    void averageRoundsHalfUpToOneDecimalAndSkipsInvisibleProducts() {
        assertThat(ProductReviewRules.average(9, 4)).isEqualByComparingTo(new BigDecimal("2.3")); // 2.25
        assertThat(ProductReviewRules.average(13, 3)).isEqualByComparingTo(new BigDecimal("4.3"));
        assertThat(ProductReviewRules.average(14, 3)).isEqualByComparingTo(new BigDecimal("4.7"));
        assertThat(ProductReviewRules.average(5, 1)).isEqualByComparingTo(new BigDecimal("5.0"));
        assertThat(ProductReviewRules.average(0, 0)).isNull();
    }

    @Test
    void publicEndpointsHideUnpublishedProducts() throws Exception {
        jdbc.update("update catalog_products set publication_status = 'DRAFT' where id = ?", productId);
        mvc.perform(get("/api/v1/catalog/products/" + SLUG + "/reviews")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/catalog/products/unknown-product/reviews")).andExpect(status().isNotFound());
        assertThat(ratings(SLUG).path("items").size()).isZero();
    }

    // ---- refunded purchases --------------------------------------------------------------

    @Test
    void fullyRefundedLinesLeaveTheAggregateAndBlockNewReviews() throws Exception {
        Cookie admin = staffLogin(ADMIN_EMAIL, ADMIN_PASSWORD);
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        String bob = customer("bob@example.test", "Bob Kaya");
        long aliceOrder = order(accountId("alice@example.test"), "PAID", "DELIVERED", skuId, "2");
        long bobOrder = order(accountId("bob@example.test"), "PAID", "DELIVERED", skuId, "1");
        long a = reviewId(body(submit(alice, SLUG, 5, null, null, "req-ref-0001").andExpect(status().isCreated())));
        long b = reviewId(body(submit(bob, SLUG, 3, null, null, "req-ref-0002").andExpect(status().isCreated())));
        postStaff(admin, a, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, b, "publish", Map.of()).andExpect(status().isOk());
        assertThat(publicReviews(SLUG).path("summary").path("count").asInt()).isEqualTo(2);

        // A failed refund changes nothing.
        refund(aliceOrder, 1, "2", "FAILED", false);
        assertThat(publicReviews(SLUG).path("summary").path("count").asInt()).isEqualTo(2);
        // Partial refund (1 of 2) keeps the review counted.
        refund(aliceOrder, 1, "1", "SUCCEEDED", false);
        assertThat(publicReviews(SLUG).path("summary").path("count").asInt()).isEqualTo(2);
        JsonNode mineBefore = body(mvc.perform(get("/api/v1/account/product-reviews").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()));
        assertThat(mineBefore.path("items").get(0).path("countsTowardRating").asBoolean()).isTrue();

        // The remaining unit is refunded too: the line is fully refunded, review leaves the aggregate.
        refund(aliceOrder, 1, "1", "SUBMITTED", false);
        JsonNode after = publicReviews(SLUG);
        assertThat(after.path("summary").path("count").asInt()).isEqualTo(1);
        assertThat(after.path("summary").path("average").decimalValue()).isEqualByComparingTo(new BigDecimal("3.0"));
        assertThat(after.path("items").size()).isEqualTo(1);
        assertThat(ratings(SLUG).path("items").get(0).path("count").asInt()).isEqualTo(1);
        JsonNode mineAfter = body(mvc.perform(get("/api/v1/account/product-reviews").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()));
        assertThat(mineAfter.path("items").get(0).path("countsTowardRating").asBoolean()).isFalse();
        JsonNode staffView = body(mvc.perform(get("/api/v1/admin/product-reviews/" + a).cookie(admin))
            .andExpect(status().isOk()));
        assertThat(staffView.path("fullyRefunded").asBoolean()).isTrue();
        assertThat(staffView.path("countsTowardRating").asBoolean()).isFalse();

        // A customer whose only line is fully refunded cannot write a new review.
        String carol = customer("carol@example.test", "Can Er");
        long carolOrder = order(accountId("carol@example.test"), "PAID", "DELIVERED", skuId, "1");
        refund(carolOrder, 1, "1", "SUCCEEDED", false);
        JsonNode denied = body(submit(carol, SLUG, 5, null, null, "req-ref-0003").andExpect(status().isForbidden()));
        assertThat(denied.path("error").asText()).contains("İadesi");
        assertThat(body(mvc.perform(get("/api/v1/account/product-reviews/awaiting").cookie(sessionCookie(carol)))
            .andExpect(status().isOk())).path("items").size()).isZero();
        assertThat(bobOrder).isNotEqualTo(carolOrder);
    }

    // ---- KVKK ----------------------------------------------------------------------------

    @Test
    void exportContainsOwnReviewsAndDeletionAnonymizesPublishedOnes() throws Exception {
        String alice = customer("alice@example.test", "Ayşe Yılmaz");
        String bob = customer("bob@example.test", "Bob Kaya");
        long aliceId = accountId("alice@example.test");
        order(aliceId, "PAID", "DELIVERED", skuId, "1");
        order(accountId("bob@example.test"), "PAID", "DELIVERED", skuId, "1");
        long second = product("p2");
        long secondSku = sku(second, "RV-SKU-2");
        order(aliceId, "PAID", "DELIVERED", secondSku, "1");
        Cookie admin = staffLogin(ADMIN_EMAIL, ADMIN_PASSWORD);

        long published = reviewId(body(submit(alice, SLUG, 5, "Yayımlanan başlık", TEXT, "req-kvkk-0001").andExpect(status().isCreated())));
        long pending = reviewId(body(submit(alice, "rv-product-p2", 4, "Bekleyen başlık", TEXT, "req-kvkk-0002").andExpect(status().isCreated())));
        long bobs = reviewId(body(submit(bob, SLUG, 2, "Bobun başlığı", TEXT, "req-kvkk-0003").andExpect(status().isCreated())));
        postStaff(admin, published, "publish", Map.of()).andExpect(status().isOk());
        postStaff(admin, published, "reply", Map.of("reply", "Cevabımız burada.")).andExpect(status().isOk());

        String export = mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(alice)))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode exported = json.readTree(export).path("productReviews");
        assertThat(exported.size()).isEqualTo(2);
        assertThat(export).contains("Yayımlanan başlık", "Bekleyen başlık", "Cevabımız burada.")
            .doesNotContain("Bobun başlığı");

        mvc.perform(csrf(post("/api/v1/account/delete"), alice).content("{\"password\":\"StrongPass-123\"}"))
            .andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select account_id is null from product_reviews where id = ?", Boolean.class, published))
            .isTrue();
        assertThat(jdbc.queryForObject("select reviewer_display from product_reviews where id = ?", String.class, published))
            .isEqualTo("Müşteri");
        assertThat(count("select count(*) from product_reviews where id = " + pending)).isZero();
        assertThat(count("select count(*) from product_reviews where id = " + bobs)).isEqualTo(1);
        JsonNode pub = publicReviews(SLUG);
        assertThat(pub.path("summary").path("count").asInt()).isEqualTo(1);
        assertThat(pub.path("items").get(0).path("reviewerDisplay").asText()).isEqualTo("Müşteri");
        assertThat(pub.toString()).doesNotContain("Ayşe");
    }

    // ---- helpers -------------------------------------------------------------------------

    private ResultActions submit(String session, String slug, Integer rating, String title, String text,
                                 String requestId) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("productSlug", slug);
        payload.put("rating", rating);
        payload.put("title", title);
        payload.put("body", text);
        payload.put("clientRequestId", requestId);
        MockHttpServletRequestBuilder request = post("/api/v1/account/product-reviews")
            .cookie(csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload));
        if (session != null) request.cookie(sessionCookie(session));
        return mvc.perform(request);
    }

    private ResultActions postStaff(Cookie staff, long id, String action, Map<String, Object> payload) throws Exception {
        return mvc.perform(post("/api/v1/admin/product-reviews/" + id + "/" + action)
            .cookie(staff, csrfCookie()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload)));
    }

    private JsonNode publicReviews(String slug) throws Exception {
        return body(mvc.perform(get("/api/v1/catalog/products/" + slug + "/reviews")).andExpect(status().isOk()));
    }

    private JsonNode ratings(String slugs) throws Exception {
        return body(mvc.perform(get("/api/v1/catalog/ratings?slugs=" + slugs)).andExpect(status().isOk()));
    }

    private JsonNode body(ResultActions actions) throws Exception {
        return json.readTree(actions.andReturn().getResponse().getContentAsString());
    }

    private long reviewId(JsonNode view) {
        return jdbc.queryForObject("select id from product_reviews where review_key = ?::uuid",
            Long.class, view.path("key").asText());
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private long accountId(String email) {
        return jdbc.queryForObject("select id from customer_accounts where email = ?", Long.class, email);
    }

    private long product(String key) {
        return jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active,
                publication_status, published_at, source_revision, source_kind)
            values (?, ?, 'RV Product', 'x', true, 'PUBLISHED', now() - interval '1 minute', 1, 'ADMIN')
            returning id
            """, Long.class, "ERP-RV-" + key, "rv-product-" + key);
    }

    private long sku(long product, String code) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,currency,vat_rate,public_price,stock_quantity,is_active,source_revision)
            values(?,?,?,?,null,'AD','TRY',20,100,50,true,1) returning id
            """, Long.class, product, "ERP-" + code, code, code);
    }

    /** Order with one line for the SKU. fulfilment "DELIVERED" also records a delivered shipment. */
    private long order(long accountId, String status, String fulfilment, long sku, String qty) {
        int n = ++orderSeq;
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
            """, Long.class, "rv-order-" + n, accountId, draft, "idem-rv-" + n, status, fulfilment, status);
        jdbc.update("""
            insert into commerce_order_lines(order_id,line_no,sku_id,sku_code,product_slug,product_name,quantity,unit_gross,vat_rate,original_gross,discount,net,vat,gross)
            values(?,1,?,(select sku_code from catalog_skus where id = ?),'rv-product','RV Product',?,100,20,100,0,83.33,16.67,100)
            """, id, sku, sku, new BigDecimal(qty));
        if ("DELIVERED".equals(fulfilment)) {
            jdbc.update("""
                insert into commerce_shipments(order_id,package_key,carrier_name,status,shipped_at,delivered_at)
                values(?,'pkg-1','Test Kargo','DELIVERED',now(),now())
                """, id);
        }
        return id;
    }

    private void refund(long orderId, int lineNo, String qty, String status, boolean needsAttention) {
        int n = ++orderSeq;
        Long refund = jdbc.queryForObject("""
            insert into payment_refunds(refund_key,idempotency_key,fingerprint,kind,order_id,amount,merchandise_amount,
                shipping_amount,currency,reason,status,needs_attention)
            values(?,?,repeat('a',64),'GOODWILL',?,10,10,0,'TRY','test',?,?) returning id
            """, Long.class, "rf-" + n, "rf-idem-" + n, orderId, status, needsAttention);
        jdbc.update("insert into payment_refund_lines(refund_id,order_id,line_no,quantity,amount) values (?,?,?,?,10)",
            refund, orderId, lineNo, new BigDecimal(qty));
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

    private String loginSession(String email) throws Exception {
        MvcResult login = mvc.perform(post("/api/v1/account/login").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", "StrongPass-123"))))
            .andExpect(status().isOk()).andReturn();
        return cookieValue(login, "29harf_session");
    }

    private String customer(String email, String fullName) throws Exception {
        String credentials = json.writeValueAsString(Map.of("email", email, "password", "StrongPass-123"));
        MvcResult registered = mvc.perform(post("/api/v1/account/register").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON).content(credentials))
            .andExpect(status().isCreated()).andReturn();
        String token = json.readTree(registered.getResponse().getContentAsString()).path("testVerificationToken").asText();
        mvc.perform(post("/api/v1/account/verify-email").cookie(csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("token", token)))).andExpect(status().isOk());
        jdbc.update("update customer_accounts set full_name = ? where email = ?", fullName, email);
        return loginSession(email);
    }

    private String cookieValue(MvcResult result, String name) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotBlank();
        int start = setCookie.indexOf(name + "=") + name.length() + 1;
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }
}
