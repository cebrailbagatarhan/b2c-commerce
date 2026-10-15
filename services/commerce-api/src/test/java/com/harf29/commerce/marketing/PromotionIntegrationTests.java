package com.harf29.commerce.marketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.pricing.PricingService;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLineInput;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

/** Admin management, RBAC, versioning/audit, DB-backed quote evaluation and the public badge. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PromotionIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String PASSWORD = "PromotionStaffStrongPass-123";
    static final String CSRF = "promotion-csrf-token-integration";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_customer_promo");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PricingService pricing;
    @Autowired com.harf29.commerce.pricing.CatalogPriceRepository catalogPrice;

    Cookie admin, manager, content, support;

    @BeforeEach
    void seed() throws Exception {
        for (String table : List.of("commerce_order_promotions", "pricing_promotion_versions",
            "pricing_promotion_targets", "pricing_promotions", "staff_audit_events", "staff_sessions",
            "staff_account_roles", "staff_accounts", "pricing_coupon_redemptions", "marketing_campaigns",
            "pricing_coupons", "catalog_skus", "catalog_product_categories", "catalog_products",
            "catalog_categories", "catalog_brands")) {
            jdbc.update("delete from " + table);
        }
        Long brand = jdbc.queryForObject("insert into catalog_brands(slug,name,erp_external_id) values('promo-marka','Promo Marka','ERP-PB') returning id", Long.class);
        Long category = jdbc.queryForObject("insert into catalog_categories(slug,name,sort_order,is_active) values('promo-kitap','Promo Kitap',1,true) returning id", Long.class);
        product("promo-defter", "ERP-PD", "PROMO-1", "50.00", brand, category);
        product("promo-kalem", "ERP-PK", "PROMO-2", "20.00", brand, category);
        product("promo-diger", "ERP-PX", "PROMO-3", "100.00", null, null);
        admin = login(staff("promo-admin@example.test", "ADMIN"));
        manager = login(staff("promo-manager@example.test", "MANAGEMENT"));
        content = login(staff("promo-content@example.test", "CONTENT"));
        support = login(staff("promo-support@example.test", "SUPPORT"));
    }

    // ------------------------------------------------------------------ RBAC

    @Test
    void contentCanViewButNotChangeAndSupportAndAnonymousAreRefused() throws Exception {
        long id = createViaApi(admin, percent("Kitapta %10", "CATEGORY", List.of("promo-kitap"), "10.00"));
        mvc.perform(get("/api/v1/admin/promotions").cookie(content)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/promotions/" + id).cookie(content)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/promotions").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/promotions")).andExpect(status().is4xxClientError());
        mvc.perform(write(post("/api/v1/admin/promotions"), content,
            percent("İzinsiz", "CATEGORY", List.of("promo-kitap"), "5.00"))).andExpect(status().isForbidden());
        Map<String, Object> edit = percent("İzinsiz", "CATEGORY", List.of("promo-kitap"), "5.00");
        edit.put("version", 1);
        mvc.perform(write(put("/api/v1/admin/promotions/" + id), content, edit)).andExpect(status().isForbidden());
        mvc.perform(write(post("/api/v1/admin/promotions"), manager,
            percent("Yönetici", "CATEGORY", List.of("promo-kitap"), "5.00"))).andExpect(status().isOk());
        assertThat(count("select count(*) from pricing_promotions")).isEqualTo(2);
    }

    // ------------------------------------------------------------------ validation

    @Test
    void invalidRulesAreRejectedBeforeTheyReachTheDatabase() throws Exception {
        List<Map<String, Object>> bad = new ArrayList<>();
        bad.add(percent("", "CATEGORY", List.of("promo-kitap"), "10.00"));
        bad.add(percent("Yüzde sıfır", "CATEGORY", List.of("promo-kitap"), "0"));
        bad.add(percent("Yüzde 101", "CATEGORY", List.of("promo-kitap"), "101"));
        bad.add(percent("Hedefsiz", "ALL", List.of(), "10.00"));
        bad.add(percent("Olmayan hedef", "CATEGORY", List.of("yok-boyle-bir-kategori"), "10.00"));
        Map<String, Object> reversed = percent("Ters tarih", "CATEGORY", List.of("promo-kitap"), "10.00");
        reversed.put("startsAt", OffsetDateTime.now().plusDays(2).toString());
        reversed.put("endsAt", OffsetDateTime.now().plusDays(1).toString());
        bad.add(reversed);
        Map<String, Object> threshold = base("Eşiksiz", "THRESHOLD_FIXED", "ALL", List.of());
        threshold.put("fixedOff", "10.00");
        bad.add(threshold);
        Map<String, Object> threeThree = base("3 al 3", "BUY_X_PAY_Y", "PRODUCT", List.of("promo-defter"));
        threeThree.put("buyQuantity", 3);
        threeThree.put("payQuantity", 3);
        bad.add(threeThree);
        Map<String, Object> threeTooMany = base("100 al", "BUY_X_PAY_Y", "PRODUCT", List.of("promo-defter"));
        threeTooMany.put("buyQuantity", 100);
        threeTooMany.put("payQuantity", 1);
        bad.add(threeTooMany);
        Map<String, Object> fractionalMoney = base("Kuruş altı", "THRESHOLD_FIXED", "ALL", List.of());
        fractionalMoney.put("fixedOff", "10.005");
        fractionalMoney.put("thresholdGross", "100.00");
        bad.add(fractionalMoney);
        Map<String, Object> badType = percent("Tip", "CATEGORY", List.of("promo-kitap"), "10.00");
        badType.put("type", "FREE_GIFT");
        bad.add(badType);
        for (Map<String, Object> body : bad) {
            mvc.perform(write(post("/api/v1/admin/promotions"), admin, body))
                .andExpect(status().isBadRequest());
        }
        assertThat(count("select count(*) from pricing_promotions")).isZero();
    }

    // ------------------------------------------------------------------ versioning + audit

    @Test
    void editsAreVersionedAuditedAndStaleEditsAreRejected() throws Exception {
        long id = createViaApi(admin, percent("Kitapta %10", "CATEGORY", List.of("promo-kitap"), "10.00"));
        assertThat(count("select version from pricing_promotions where id = " + id)).isEqualTo(1);

        Map<String, Object> edit = percent("Kitapta %15", "CATEGORY", List.of("promo-kitap"), "15.00");
        edit.put("version", 1);
        JsonNode updated = send(write(put("/api/v1/admin/promotions/" + id), manager, edit));
        assertThat(updated.path("promotion").path("version").asInt()).isEqualTo(2);
        assertThat(updated.path("promotion").path("name").asText()).isEqualTo("Kitapta %15");
        assertThat(updated.path("versions").size()).isEqualTo(2);
        assertThat(updated.path("versions").get(0).path("snapshot").path("percentOff").decimalValue())
            .isEqualByComparingTo("15.00");
        assertThat(updated.path("versions").get(1).path("snapshot").path("percentOff").decimalValue())
            .isEqualByComparingTo("10.00");

        // the same stale version again is a conflict and changes nothing
        mvc.perform(write(put("/api/v1/admin/promotions/" + id), admin, edit)).andExpect(status().isConflict());
        assertThat(count("select version from pricing_promotions where id = " + id)).isEqualTo(2);
        assertThat(count("select count(*) from pricing_promotion_versions where promotion_id = " + id)).isEqualTo(2);

        assertThat(count("select count(*) from staff_audit_events where action = 'PROMOTION_CREATE' and target_key = '" + id + "'")).isEqualTo(1);
        assertThat(count("select count(*) from staff_audit_events where action = 'PROMOTION_UPDATE' and target_key = '" + id + "'")).isEqualTo(1);
        mvc.perform(write(put("/api/v1/admin/promotions/999999"), admin, edit)).andExpect(status().isNotFound());
    }

    @Test
    void concurrentEditsWithTheSameVersionLetExactlyOneWin() throws Exception {
        long id = createViaApi(admin, percent("Yarış", "CATEGORY", List.of("promo-kitap"), "10.00"));
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Map<String, Object> edit = percent("Yarış " + i, "CATEGORY", List.of("promo-kitap"), "10.00");
            edit.put("version", 1);
            results.add(pool.submit(() -> {
                start.await();
                return mvc.perform(write(put("/api/v1/admin/promotions/" + id), admin, edit))
                    .andReturn().getResponse().getStatus();
            }));
        }
        start.countDown();
        int ok = 0, conflict = 0;
        for (Future<Integer> result : results) {
            int status = result.get();
            if (status == 200) ok++;
            else if (status == 409) conflict++;
        }
        pool.shutdown();
        assertThat(ok).isEqualTo(1);
        assertThat(conflict).isEqualTo(threads - 1);
        assertThat(count("select version from pricing_promotions where id = " + id)).isEqualTo(2);
        assertThat(count("select count(*) from pricing_promotion_versions where promotion_id = " + id)).isEqualTo(2);
    }

    // ------------------------------------------------------------------ quote against the database

    @Test
    void quoteAppliesOnlyActiveRulesInsideTheirWindowByPriorityThenId() throws Exception {
        createViaApi(admin, percent("Kitapta %10", "CATEGORY", List.of("promo-kitap"), "10.00"));
        Map<String, Object> inactive = percent("Pasif %50", "CATEGORY", List.of("promo-kitap"), "50.00");
        inactive.put("active", false);
        createViaApi(admin, inactive);
        Map<String, Object> future = percent("Gelecek %50", "CATEGORY", List.of("promo-kitap"), "50.00");
        future.put("startsAt", OffsetDateTime.now().plusDays(1).toString());
        future.put("endsAt", OffsetDateTime.now().plusDays(2).toString());
        createViaApi(admin, future);
        Map<String, Object> expired = percent("Bitmiş %50", "CATEGORY", List.of("promo-kitap"), "50.00");
        expired.put("startsAt", OffsetDateTime.now().minusDays(2).toString());
        expired.put("endsAt", OffsetDateTime.now().minusDays(1).toString());
        createViaApi(admin, expired);

        Quote quote = pricing.quote(List.of(new QuoteLineInput("PROMO-1", new BigDecimal("2")),
            new QuoteLineInput("PROMO-3", BigDecimal.ONE)), null);
        assertThat(quote.promotions()).hasSize(1);
        assertThat(quote.promotions().getFirst().name()).isEqualTo("Kitapta %10");
        assertThat(quote.promotionDiscount()).isEqualByComparingTo("10.00");   // 10% of 2 x 50.00
        assertThat(quote.lines().get(0).promotionName()).isEqualTo("Kitapta %10");
        assertThat(quote.lines().get(1).promotionId()).isNull();

        // a higher-priority (lower number) rule wins the same line
        Map<String, Object> better = percent("Öncelikli %20", "CATEGORY", List.of("promo-kitap"), "20.00");
        better.put("priority", 1);
        createViaApi(admin, better);
        Quote again = pricing.quote(List.of(new QuoteLineInput("PROMO-1", new BigDecimal("2"))), null);
        assertThat(again.promotions()).hasSize(1);
        assertThat(again.promotions().getFirst().name()).isEqualTo("Öncelikli %20");
        assertThat(again.promotionDiscount()).isEqualByComparingTo("20.00");
    }

    @Test
    void thresholdBrandAndBuyXPayYRulesWorkAgainstRealCatalogData() throws Exception {
        Map<String, Object> threshold = base("150 TL üzeri 25 TL", "THRESHOLD_FIXED", "ALL", List.of());
        threshold.put("thresholdGross", "150.00");
        threshold.put("fixedOff", "25.00");
        threshold.put("priority", 50);
        createViaApi(admin, threshold);
        Map<String, Object> brand = base("Marka 3 al 2", "BUY_X_PAY_Y", "BRAND", List.of("promo-marka"));
        brand.put("buyQuantity", 3);
        brand.put("payQuantity", 2);
        brand.put("priority", 10);
        createViaApi(admin, brand);

        // PROMO-1 (50.00) x2 + PROMO-2 (20.00) x1 are the brand: 3 units -> cheapest (20.00) free,
        // which claims only the PROMO-2 line. The threshold rule then sees the unclaimed PROMO-1 and
        // PROMO-3 lines: 100.00 + 100.00 >= 150.00 -> 25.00 off.
        Quote below = pricing.quote(List.of(new QuoteLineInput("PROMO-1", new BigDecimal("2")),
            new QuoteLineInput("PROMO-2", BigDecimal.ONE), new QuoteLineInput("PROMO-3", BigDecimal.ONE)), null);
        assertThat(below.promotions()).extracting(PricingService.AppliedPromotion::name)
            .containsExactly("Marka 3 al 2", "150 TL üzeri 25 TL");
        assertThat(below.promotionDiscount()).isEqualByComparingTo("45.00");
        // the same cart without PROMO-3: the unclaimed PROMO-1 line is only 100.00 -> threshold not met
        Quote brandOnly = pricing.quote(List.of(new QuoteLineInput("PROMO-1", new BigDecimal("2")),
            new QuoteLineInput("PROMO-2", BigDecimal.ONE)), null);
        assertThat(brandOnly.promotions()).extracting(PricingService.AppliedPromotion::name)
            .containsExactly("Marka 3 al 2");

        Quote above = pricing.quote(List.of(new QuoteLineInput("PROMO-3", new BigDecimal("2"))), null);
        assertThat(above.promotions()).extracting(PricingService.AppliedPromotion::name)
            .containsExactly("150 TL üzeri 25 TL");
        assertThat(above.promotionDiscount()).isEqualByComparingTo("25.00");
        assertThat(above.grandTotal()).isEqualByComparingTo("254.90");
    }

    @Test
    void couponCombinationFollowsTheStackableFlag() throws Exception {
        jdbc.update("""
            insert into pricing_coupons(code, discount_type, discount_value, starts_at, ends_at, is_active)
            values ('PROMOKUPON', 'FIXED', 10.00, now() - interval '1 hour', now() + interval '1 day', true)
            """);
        Map<String, Object> stackable = percent("Birleşebilir %10", "PRODUCT", List.of("promo-defter"), "10.00");
        stackable.put("stackableWithCoupon", true);
        long stackableId = createViaApi(admin, stackable);
        Quote withBoth = pricing.quote(List.of(new QuoteLineInput("PROMO-1", BigDecimal.ONE),
            new QuoteLineInput("PROMO-3", BigDecimal.ONE)), "PROMOKUPON");
        assertThat(withBoth.promotionDiscount()).isEqualByComparingTo("5.00");
        assertThat(withBoth.couponDiscount()).isEqualByComparingTo("10.00");
        assertThat(withBoth.discount()).isEqualByComparingTo("15.00");

        // flip to not-stackable: the coupon moves to the other line only
        Map<String, Object> exclusive = percent("Birleşemez %10", "PRODUCT", List.of("promo-defter"), "10.00");
        exclusive.put("version", 1);
        exclusive.put("stackableWithCoupon", false);
        send(write(put("/api/v1/admin/promotions/" + stackableId), admin, exclusive));
        Quote exclusiveQuote = pricing.quote(List.of(new QuoteLineInput("PROMO-1", BigDecimal.ONE),
            new QuoteLineInput("PROMO-3", BigDecimal.ONE)), "PROMOKUPON");
        assertThat(exclusiveQuote.lines().get(0).discount()).isEqualByComparingTo("5.00");
        assertThat(exclusiveQuote.lines().get(1).discount()).isEqualByComparingTo("10.00");
    }

    // ------------------------------------------------------------------ category inheritance

    @Test
    void parentCategoryTargetCoversDescendantsButCouponsKeepDirectMembership() throws Exception {
        Long child = jdbc.queryForObject("select id from catalog_categories where slug = 'promo-kitap'", Long.class);
        Long middle = jdbc.queryForObject("insert into catalog_categories(slug,name,sort_order,is_active) values('promo-orta','Orta',2,true) returning id", Long.class);
        Long root = jdbc.queryForObject("insert into catalog_categories(slug,name,sort_order,is_active) values('promo-kok','Kök',3,true) returning id", Long.class);
        jdbc.update("insert into catalog_categories(slug,name,sort_order,is_active) values('promo-kardes','Kardeş',4,true)");
        jdbc.update("update catalog_categories set parent_id = ? where id = ?", middle, child);
        jdbc.update("update catalog_categories set parent_id = ? where id = ?", root, middle);

        // The root covers the grandchild's products; a sibling category covers nothing; unrelated products stay out.
        createViaApi(admin, percent("Kökte %10", "CATEGORY", List.of("promo-kok"), "10.00"));
        createViaApi(admin, percent("Kardeşte %50", "CATEGORY", List.of("promo-kardes"), "50.00"));
        Quote quote = pricing.quote(List.of(new QuoteLineInput("PROMO-1", new BigDecimal("2")),
            new QuoteLineInput("PROMO-3", BigDecimal.ONE)), null);
        assertThat(quote.promotions()).hasSize(1);
        assertThat(quote.promotions().getFirst().name()).isEqualTo("Kökte %10");
        assertThat(quote.lines().get(0).promotionName()).isEqualTo("Kökte %10");
        assertThat(quote.lines().get(0).promotionDiscount()).isEqualByComparingTo("10.00");
        assertThat(quote.lines().get(1).promotionId()).isNull();

        // A direct match still works and an intermediate target works too.
        createViaApi(admin, percent("Ortada %20", "CATEGORY", List.of("promo-orta"), "20.00"));
        Quote middleWins = pricing.quote(List.of(new QuoteLineInput("PROMO-2", new BigDecimal("1"))), null);
        assertThat(middleWins.promotions()).hasSize(1);   // one promotion per line; equal priority -> lower id ("Kökte")
        assertThat(middleWins.promotions().getFirst().name()).isEqualTo("Kökte %10");

        // The public badge uses the same inheritance.
        Map<String, Object> badge = base("Kökte 3 al 2 öde", "BUY_X_PAY_Y", "CATEGORY", List.of("promo-kok"));
        badge.put("buyQuantity", 3);
        badge.put("payQuantity", 2);
        badge.put("priority", 1);
        createViaApi(admin, badge);
        assertThat(body(mvc.perform(get("/api/v1/marketing/promotions/product/promo-defter")).andReturn()).size()).isEqualTo(1);
        assertThat(body(mvc.perform(get("/api/v1/marketing/promotions/product/promo-diger")).andReturn()).size()).isZero();

        // An inactive ancestor cuts the chain: the root is hidden, so its promotion no longer reaches the product.
        jdbc.update("update catalog_categories set is_active = false where id = ?", root);
        Quote cut = pricing.quote(List.of(new QuoteLineInput("PROMO-1", BigDecimal.ONE)), null);
        assertThat(cut.promotions().stream().map(p -> p.name())).doesNotContain("Kökte %10", "Kökte 3 al 2 öde");
        jdbc.update("update catalog_categories set is_active = true where id = ?", root);

        // Coupons are deliberately unchanged: direct membership only.
        var sku = catalogPrice.findSellableSku("PROMO-1").orElseThrow();
        assertThat(catalogPrice.matchesTarget(sku, "CATEGORY", "promo-orta")).isFalse();
        assertThat(catalogPrice.matchesTarget(sku, "CATEGORY", "promo-kok")).isFalse();
    }

    // ------------------------------------------------------------------ public badge

    @Test
    void publicBadgeListsOnlyActiveBuyXPayYRulesForTheProduct() throws Exception {
        Map<String, Object> rule = base("3 al 2 öde", "BUY_X_PAY_Y", "PRODUCT", List.of("promo-defter"));
        rule.put("buyQuantity", 3);
        rule.put("payQuantity", 2);
        long id = createViaApi(admin, rule);
        createViaApi(admin, percent("Yüzde rozet olmaz", "PRODUCT", List.of("promo-defter"), "10.00"));

        JsonNode badges = body(mvc.perform(get("/api/v1/marketing/promotions/product/promo-defter"))
            .andExpect(status().isOk()).andReturn());
        assertThat(badges.size()).isEqualTo(1);
        assertThat(badges.get(0).path("label").asText()).isEqualTo("3 al 2 öde");
        assertThat(body(mvc.perform(get("/api/v1/marketing/promotions/product/promo-kalem")).andReturn()).size()).isZero();
        assertThat(body(mvc.perform(get("/api/v1/marketing/promotions/product/yok")).andReturn()).size()).isZero();

        jdbc.update("update pricing_promotions set is_active = false where id = ?", id);
        assertThat(body(mvc.perform(get("/api/v1/marketing/promotions/product/promo-defter")).andReturn()).size()).isZero();
        jdbc.update("update pricing_promotions set is_active = true, ends_at = now() - interval '1 second', starts_at = now() - interval '1 day' where id = ?", id);
        assertThat(body(mvc.perform(get("/api/v1/marketing/promotions/product/promo-defter")).andReturn()).size()).isZero();
    }

    // ------------------------------------------------------------------ helpers

    private Map<String, Object> base(String name, String type, String scope, List<String> keys) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("type", type);
        body.put("targetScope", scope);
        body.put("targetKeys", keys);
        body.put("startsAt", OffsetDateTime.now().minusHours(1).toString());
        body.put("endsAt", OffsetDateTime.now().plusDays(7).toString());
        body.put("active", true);
        body.put("priority", 100);
        body.put("stackableWithCoupon", false);
        return body;
    }

    private Map<String, Object> percent(String name, String scope, List<String> keys, String percent) {
        Map<String, Object> body = base(name, "PERCENT_OFF", scope, keys);
        body.put("percentOff", new BigDecimal(percent));
        return body;
    }

    private long createViaApi(Cookie who, Map<String, Object> body) throws Exception {
        return send(write(post("/api/v1/admin/promotions"), who, body)).path("promotion").path("id").asLong();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder write(
        org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder, Cookie who, Object body
    ) {
        return builder.cookie(who, new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
            .header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
    }

    private JsonNode send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) throws Exception {
        return body(mvc.perform(builder).andExpect(status().isOk()).andReturn());
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private long count(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private void product(String slug, String erpId, String skuCode, String price, Long brand, Long category) {
        Long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id,slug,brand_id,name,description,is_active,publication_status,published_at,source_revision)
            values(?,?,?,?,'x',true,'PUBLISHED',now()-interval '1 day',1) returning id
            """, Long.class, erpId, slug, brand, slug);
        if (category != null) {
            jdbc.update("insert into catalog_product_categories(product_id,category_id,sort_order,is_primary) values(?,?,0,true)", id, category);
        }
        jdbc.update("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,currency,vat_rate,public_price,stock_quantity,is_active,source_revision)
            values(?,?,?,?,?,'AD','TRY',20.00,?,1000,true,1)
            """, id, "ERP-" + skuCode, skuCode, "default", "8690" + String.format("%09d", Math.abs(skuCode.hashCode()) % 1_000_000_000), new BigDecimal(price));
    }

    private String staff(String email, String role) {
        Long id = jdbc.queryForObject("insert into staff_accounts(email,normalized_email,password_hash,status) values(?,?,?,'ACTIVE') returning id",
            Long.class, email, email, passwordEncoder.encode(PASSWORD));
        jdbc.update("insert into staff_account_roles(staff_account_id,role) values(?,?)", id, role);
        return email;
    }

    private Cookie login(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
            .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }
}
