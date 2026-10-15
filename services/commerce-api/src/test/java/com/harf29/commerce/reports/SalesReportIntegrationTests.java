package com.harf29.commerce.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Sales report math against a hand-computed fixture (see comments on each order). Istanbul is
 * UTC+3: 20:59:59Z is still the same Istanbul day, 21:00:00Z is already the next one.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SalesReportIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "report-admin@example.test");
        registry.add("staff.bootstrap-password", () -> "ReportAdminStrongPass-123");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    private static final String BASE = "/api/v1/admin/analytics/sales-report/";
    private static final String SEPTEMBER = "from=2026-09-01&to=2026-09-30";

    private long accountA, accountB, accountC;
    private long sku1, sku2, sku3;

    @BeforeAll
    void seed() {
        accountA = account("report-a@example.test");
        accountB = account("report-b@example.test");
        accountC = account("report-c@example.test");

        long catElectronics = id("insert into catalog_categories(slug, name, sort_order, is_active) values ('elektronik','Elektronik',1,true) returning id");
        long catHome = id("insert into catalog_categories(slug, name, sort_order, is_active) values ('ev','Ev',2,true) returning id");
        long brandX = id("insert into catalog_brands(slug, name) values ('brand-x','BrandX') returning id");
        long brandY = id("insert into catalog_brands(slug, name) values ('brand-y','BrandY') returning id");
        sku1 = sku("P1", "S-1", brandX, catElectronics, new BigDecimal("999.00"));
        sku2 = sku("P2", "S-2", brandX, catElectronics, new BigDecimal("999.00"));
        sku3 = sku("P3", "S-3", brandY, catHome, new BigDecimal("999.00"));

        // O1: Istanbul 2026-09-10 23:59:59. S1 x2 = 200 gross. Shipping 79.90 (net 66.58, vat 13.32).
        long o1 = order("O1", accountA, "PAID", "2026-09-10T20:59:59Z", null, "200.00", "0.00", "79.90", "233.25", "46.65", "279.90", null);
        line(o1, 1, sku1, "S-1", "Product One", "2", "200.00", "0.00", "166.67", "33.33", "200.00");
        // O2: Istanbul 2026-09-11 00:00:00. Coupon YAZ10 = 40. S1 x1 (100-10), S2 x3 (300-30). Free shipping.
        long o2 = order("O2", accountA, "PAID", "2026-09-10T21:00:00Z", "YAZ10", "400.00", "40.00", "0.00", "300.00", "60.00", "360.00", null);
        line(o2, 1, sku1, "S-1", "Product One", "1", "100.00", "10.00", "75.00", "15.00", "90.00");
        line(o2, 2, sku2, "S-2", "Product Two", "3", "300.00", "30.00", "225.00", "45.00", "270.00");
        // O3: 2026-09-12 13:00 Istanbul. S3 x1 = 120. Account B (first paid order was in August).
        long o3 = order("O3", accountB, "PAID", "2026-09-12T10:00:00Z", null, "120.00", "0.00", "79.90", "166.58", "33.32", "199.90", null);
        line(o3, 1, sku3, "S-3", "Product Three", "1", "120.00", "0.00", "100.00", "20.00", "120.00");
        // O4: B's earlier paid order (August) - outside the September range.
        long o4 = order("O4", accountB, "PAID", "2026-08-20T10:00:00Z", null, "120.00", "0.00", "79.90", "166.58", "33.32", "199.90", null);
        line(o4, 1, sku3, "S-3", "Product Three", "1", "120.00", "0.00", "100.00", "20.00", "120.00");
        // O9: 2026-09-30 23:59 Istanbul (last day). S2 x1 = 100. Account C.
        long o9 = order("O9", accountC, "PAID", "2026-09-30T20:59:00Z", null, "100.00", "0.00", "79.90", "149.91", "29.99", "179.90", null);
        line(o9, 1, sku2, "S-2", "Product Two", "1", "100.00", "0.00", "83.33", "16.67", "100.00");
        // O10: 2026-10-01 00:00 Istanbul - belongs to October, not September.
        long o10 = order("O10", accountA, "PAID", "2026-09-30T21:00:00Z", null, "50.00", "0.00", "79.90", "108.25", "21.65", "129.90", null);
        line(o10, 1, sku1, "S-1", "Product One", "1", "50.00", "0.00", "41.67", "8.33", "50.00");

        // Never counted as revenue, but counted in "excluded" (created in range).
        for (String status : new String[] {"CANCELLED", "PAYMENT_REVIEW", "AWAITING_PAYMENT", "EXPIRED"}) {
            long other = order("X-" + status, accountC, status, null, null, "999.00", "0.00", "0.00", "832.50", "166.50", "999.00",
                "2026-09-15T10:00:00Z");
            line(other, 1, sku1, "S-1", "Product One", "9", "999.00", "0.00", "832.50", "166.50", "999.00");
        }

        // Returns: R1 APPROVED S2 x1 (O2 line 2), R2 SUBMITTED S1 x1 (O1 line 1),
        // R3 REJECTED S1 x1 (O2 line 1), R4 WITHDRAWN S2 x1 (O9 line 1) -> the last two do not count.
        returnRequest("R1", o2, "APPROVED", 2, "1");
        returnRequest("R2", o1, "SUBMITTED", 1, "1");
        returnRequest("R3", o2, "REJECTED", 1, "1");
        returnRequest("R4", o9, "WITHDRAWN", 1, "1");

        createStaff("report-mgmt@example.test", "MANAGEMENT");
        createStaff("report-support@example.test", "SUPPORT");
        createStaff("report-warehouse@example.test", "WAREHOUSE");
        createStaff("report-content@example.test", "CONTENT");
    }

    // ---- overview --------------------------------------------------------

    @Test
    void totalsAreComputedFromPaidOrderSnapshotsOnly() throws Exception {
        JsonNode body = call("overview?" + SEPTEMBER + "&group=day", login("report-admin@example.test"));
        JsonNode t = body.path("totals");
        assertThat(t.path("orders").asLong()).isEqualTo(4);
        assertMoney(t.path("gross"), "1019.70");
        assertMoney(t.path("net"), "849.74");
        assertMoney(t.path("tax"), "169.96");
        assertMoney(t.path("discount"), "40.00");
        assertMoney(t.path("shipping"), "239.70");
        assertMoney(t.path("merchandise"), "820.00");
        // gross = merchandise - discount + shipping; net + tax = gross
        assertMoney(t.path("averageOrderValue"), "254.93");
        assertMoney(t.path("averageNetOrderValue"), "212.44");
        assertThat(body.path("meta").path("timeZone").asText()).isEqualTo("Europe/Istanbul");
    }

    @Test
    void istanbulMidnightDecidesTheDay() throws Exception {
        JsonNode series = call("overview?" + SEPTEMBER + "&group=day", login("report-admin@example.test")).path("series");
        assertThat(series).hasSize(30);
        assertThat(day(series, "2026-09-10").path("orders").asLong()).isEqualTo(1);
        assertMoney(day(series, "2026-09-10").path("gross"), "279.90");
        assertThat(day(series, "2026-09-11").path("orders").asLong()).isEqualTo(1);
        assertMoney(day(series, "2026-09-11").path("gross"), "360.00");
        assertMoney(day(series, "2026-09-12").path("gross"), "199.90");
        assertMoney(day(series, "2026-09-30").path("gross"), "179.90");
        assertThat(day(series, "2026-09-13").path("orders").asLong()).isZero();
        assertMoney(day(series, "2026-09-13").path("gross"), "0.00");
        // O10 (Istanbul 2026-10-01 00:00) is outside a September report ...
        JsonNode october = call("overview?from=2026-10-01&to=2026-10-01&group=day", login("report-admin@example.test"));
        assertThat(october.path("totals").path("orders").asLong()).isEqualTo(1);
        assertMoney(october.path("totals").path("gross"), "129.90");
        // ... and a UTC-based filter would have put O2 on 2026-09-10; Istanbul puts it on the 11th.
        JsonNode tenth = call("overview?from=2026-09-10&to=2026-09-10&group=day", login("report-admin@example.test"));
        assertThat(tenth.path("totals").path("orders").asLong()).isEqualTo(1);
    }

    @Test
    void weekAndMonthGrouping() throws Exception {
        Cookie admin = login("report-admin@example.test");
        JsonNode weeks = call("overview?" + SEPTEMBER + "&group=week", admin).path("series");
        assertThat(weeks).hasSize(5);
        assertThat(weeks.get(0).path("periodStart").asText()).isEqualTo("2026-08-31");
        assertThat(day(weeks, "2026-09-07").path("orders").asLong()).isEqualTo(3);
        assertMoney(day(weeks, "2026-09-07").path("gross"), "839.80");
        assertMoney(day(weeks, "2026-09-28").path("gross"), "179.90");
        JsonNode months = call("overview?" + SEPTEMBER + "&group=month", admin).path("series");
        assertThat(months).hasSize(1);
        assertThat(months.get(0).path("orders").asLong()).isEqualTo(4);
        assertMoney(months.get(0).path("gross"), "1019.70");
    }

    @Test
    void newAndReturningCustomersAreCountsOnly() throws Exception {
        Cookie admin = login("report-admin@example.test");
        MvcResult result = mvc.perform(get(BASE + "overview?" + SEPTEMBER + "&group=day").cookie(admin)).andExpect(status().isOk()).andReturn();
        String raw = result.getResponse().getContentAsString();
        JsonNode body = json.readTree(raw);
        assertThat(body.path("customers").path("newCustomers").asLong()).isEqualTo(2);
        assertThat(body.path("customers").path("returningCustomers").asLong()).isEqualTo(1);
        JsonNode series = body.path("series");
        assertThat(day(series, "2026-09-10").path("newCustomers").asLong()).isEqualTo(1);
        assertThat(day(series, "2026-09-11").path("returningCustomers").asLong()).isEqualTo(1);
        assertThat(day(series, "2026-09-12").path("returningCustomers").asLong()).isEqualTo(1);
        assertThat(day(series, "2026-09-30").path("newCustomers").asLong()).isEqualTo(1);
        // KVKK: aggregate only.
        assertThat(raw).doesNotContain("example.test", "accountId", "email");
    }

    @Test
    void unpaidCancelledAndReviewOrdersAreExcludedButCounted() throws Exception {
        JsonNode excluded = call("overview?" + SEPTEMBER + "&group=day", login("report-admin@example.test")).path("excludedOrders");
        for (String status : new String[] {"CANCELLED", "PAYMENT_REVIEW", "AWAITING_PAYMENT", "EXPIRED"}) {
            assertThat(excluded.path(status).asLong()).as(status).isEqualTo(1);
        }
    }

    // ---- dimensions ------------------------------------------------------

    @Test
    void productsTopNAndOther() throws Exception {
        JsonNode body = call("products?" + SEPTEMBER + "&top=2", login("report-mgmt@example.test"));
        JsonNode rows = body.path("rows");
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).path("code").asText()).isEqualTo("S-2");
        assertMoney(rows.get(0).path("gross"), "370.00");
        assertMoney(rows.get(0).path("quantity"), "4");
        assertThat(rows.get(0).path("orders").asLong()).isEqualTo(2);
        assertMoney(rows.get(0).path("merchandise"), "400.00");
        assertMoney(rows.get(0).path("discount"), "30.00");
        assertMoney(rows.get(0).path("net"), "308.33");
        assertMoney(rows.get(0).path("tax"), "61.67");
        assertMoney(rows.get(0).path("sharePercent"), "47.44");
        assertThat(rows.get(1).path("code").asText()).isEqualTo("S-1");
        assertMoney(rows.get(1).path("gross"), "290.00");
        assertMoney(rows.get(1).path("sharePercent"), "37.18");
        JsonNode other = rows.get(2);
        assertThat(other.path("other").asBoolean()).isTrue();
        assertThat(other.path("label").asText()).isEqualTo("Diğer (1)");
        assertMoney(other.path("gross"), "120.00");
        assertMoney(other.path("sharePercent"), "15.38");
        assertMoney(body.path("gross"), "780.00");
        assertThat(body.path("groupCount").asInt()).isEqualTo(3);
        // The report ignores live catalog prices (999.00): changing the price must not change it.
        jdbc.update("update catalog_skus set public_price = 1.00");
        assertMoney(call("products?" + SEPTEMBER + "&top=2", login("report-mgmt@example.test")).path("rows").get(0).path("gross"), "370.00");
    }

    @Test
    void categoriesAndBrands() throws Exception {
        Cookie admin = login("report-admin@example.test");
        JsonNode categories = call("categories?" + SEPTEMBER, admin).path("rows");
        assertThat(categories).hasSize(2);
        assertThat(categories.get(0).path("label").asText()).isEqualTo("Elektronik");
        assertMoney(categories.get(0).path("gross"), "660.00");
        assertThat(categories.get(0).path("orders").asLong()).isEqualTo(3);
        assertThat(categories.get(1).path("label").asText()).isEqualTo("Ev");
        JsonNode brands = call("brands?" + SEPTEMBER + "&top=1", admin).path("rows");
        assertThat(brands).hasSize(2);
        assertThat(brands.get(0).path("label").asText()).isEqualTo("BrandX");
        assertMoney(brands.get(0).path("gross"), "660.00");
        assertThat(brands.get(1).path("other").asBoolean()).isTrue();
        assertMoney(brands.get(1).path("gross"), "120.00");
    }

    @Test
    void couponUsageAndDiscountTotals() throws Exception {
        JsonNode body = call("coupons?" + SEPTEMBER, login("report-admin@example.test"));
        assertThat(body.path("paidOrders").asLong()).isEqualTo(4);
        assertThat(body.path("couponOrders").asLong()).isEqualTo(1);
        assertMoney(body.path("couponOrderSharePercent"), "25.00");
        assertMoney(body.path("totalDiscount"), "40.00");
        JsonNode row = body.path("rows").get(0);
        assertThat(row.path("code").asText()).isEqualTo("YAZ10");
        assertThat(row.path("orders").asLong()).isEqualTo(1);
        assertMoney(row.path("discount"), "40.00");
        assertMoney(row.path("gross"), "360.00");
        assertMoney(row.path("averageDiscount"), "40.00");
    }

    @Test
    void promotionDiscountIsReportedAsAggregateAndSplitFromCouponDiscount() throws Exception {
        long p1 = order("PR1", accountA, "PAID", "2026-11-05T10:00:00Z", "KUP10", "200.00", "30.00", "79.90", "208.25", "41.65", "249.90", null);
        line(p1, 1, sku1, "S-1", "Product One", "2", "200.00", "30.00", "141.67", "28.33", "170.00");
        long p2 = order("PR2", accountB, "PAID", "2026-11-06T10:00:00Z", null, "100.00", "10.00", "79.90", "158.25", "31.65", "189.90", null);
        line(p2, 1, sku2, "S-2", "Product Two", "1", "100.00", "10.00", "75.00", "15.00", "90.00");
        long p3 = order("PR3", accountC, "PAID", "2026-11-07T10:00:00Z", "KUP5", "100.00", "5.00", "79.90", "158.25", "31.65", "174.90", null);
        line(p3, 1, sku2, "S-2", "Product Two", "1", "100.00", "5.00", "79.17", "15.83", "95.00");
        // An unpaid order with a promotion must not be reported.
        long unpaid = order("PR4", accountC, "AWAITING_PAYMENT", null, null, "100.00", "50.00", "0.00", "41.67", "8.33", "50.00", "2026-11-08T10:00:00Z");
        for (long[] promo : new long[][] {{p1, 20}, {p2, 10}, {unpaid, 50}}) {
            jdbc.update("update commerce_orders set promotion_discount = ? where id = ?", new BigDecimal(promo[1]), promo[0]);
        }
        promotion(p1, 11, "Kitapta %15", "PERCENT_OFF", "15.00");
        promotion(p1, 12, "3 al 2 öde", "BUY_X_PAY_Y", "5.00");
        promotion(p2, 11, "Kitapta %15", "PERCENT_OFF", "10.00");
        promotion(unpaid, 11, "Kitapta %15", "PERCENT_OFF", "50.00");

        Cookie admin = login("report-admin@example.test");
        String november = "from=2026-11-01&to=2026-11-30";
        JsonNode promotions = call("promotions?" + november, admin);
        assertThat(promotions.path("paidOrders").asLong()).isEqualTo(3);
        assertThat(promotions.path("promotionOrders").asLong()).isEqualTo(2);
        assertMoney(promotions.path("promotionOrderSharePercent"), "66.67");
        assertMoney(promotions.path("totalDiscount"), "30.00");
        JsonNode rows = promotions.path("rows");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).path("name").asText()).isEqualTo("Kitapta %15");
        assertThat(rows.get(0).path("orders").asLong()).isEqualTo(2);
        assertMoney(rows.get(0).path("discount"), "25.00");
        assertMoney(rows.get(0).path("averageDiscount"), "12.50");
        assertThat(rows.get(1).path("name").asText()).isEqualTo("3 al 2 öde");
        assertMoney(rows.get(1).path("discount"), "5.00");
        assertThat(promotions.toString()).doesNotContain("@example.test", "accountId", "email");

        JsonNode totals = call("overview?" + november + "&group=month", admin).path("totals");
        assertMoney(totals.path("discount"), "45.00");
        assertMoney(totals.path("promotionDiscount"), "30.00");
        JsonNode coupons = call("coupons?" + november, admin);
        assertMoney(coupons.path("totalDiscount"), "15.00");   // coupon part only: 10.00 + 5.00
        assertThat(coupons.path("rows").get(0).path("code").asText()).isEqualTo("KUP10");
        assertMoney(coupons.path("rows").get(0).path("discount"), "10.00");

        mvc.perform(get(BASE + "promotions?" + november).cookie(login("report-support@example.test")))
            .andExpect(status().isForbidden());
    }

    private void promotion(long orderId, long promotionId, String name, String type, String discount) {
        jdbc.update("""
            insert into commerce_order_promotions(order_id, promotion_id, promotion_name, promo_type, discount, stackable_with_coupon)
            values (?, ?, ?, ?, ?, false)
            """, orderId, promotionId, name, type, new BigDecimal(discount));
    }

    @Test
    void returnRateExcludesRejectedAndWithdrawn() throws Exception {
        Cookie admin = login("report-admin@example.test");
        JsonNode products = call("returns?" + SEPTEMBER + "&dimension=product", admin);
        assertMoney(products.path("soldQuantity"), "8");
        assertMoney(products.path("returnedQuantity"), "2");
        assertMoney(products.path("returnRatePercent"), "25.00");
        JsonNode rows = products.path("rows");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).path("code").asText()).isEqualTo("S-1");
        assertMoney(rows.get(0).path("soldQuantity"), "3");
        assertMoney(rows.get(0).path("returnedQuantity"), "1");
        assertMoney(rows.get(0).path("returnRatePercent"), "33.33");
        assertThat(rows.get(1).path("code").asText()).isEqualTo("S-2");
        assertMoney(rows.get(1).path("returnRatePercent"), "25.00");
        JsonNode categories = call("returns?" + SEPTEMBER + "&dimension=category", admin).path("rows");
        assertThat(categories).hasSize(1);
        assertThat(categories.get(0).path("label").asText()).isEqualTo("Elektronik");
        assertMoney(categories.get(0).path("returnRatePercent"), "28.57");
    }

    // ---- validation, roles, plan -----------------------------------------

    @Test
    void validatesRangeGroupingAndTopN() throws Exception {
        Cookie admin = login("report-admin@example.test");
        for (String bad : new String[] {
            "overview?from=2026-09-30&to=2026-09-01",
            "overview?from=2025-01-01&to=2026-01-02", // 367 days
            "overview?from=2026-09-01&to=2026-09-30&group=hour",
            "overview?from=2026-09-01",
            "overview?from=nope&to=2026-09-30",
            "products?from=2026-09-01&to=2026-09-30&top=0",
            "products?from=2026-09-01&to=2026-09-30&top=51",
            "returns?from=2026-09-01&to=2026-09-30&dimension=brand",
        }) {
            mvc.perform(get(BASE + bad).cookie(admin)).andExpect(status().isBadRequest());
        }
        // Exactly 366 days is allowed.
        mvc.perform(get(BASE + "overview?from=2025-01-01&to=2026-01-01&group=month").cookie(admin)).andExpect(status().isOk());
    }

    @Test
    void onlyManagementAndAdminCanRead() throws Exception {
        for (String path : new String[] {"overview", "categories", "brands", "products", "coupons", "promotions", "returns"}) {
            mvc.perform(get(BASE + path + "?" + SEPTEMBER)).andExpect(status().isUnauthorized());
            for (String email : new String[] {"report-support@example.test", "report-warehouse@example.test", "report-content@example.test"}) {
                mvc.perform(get(BASE + path + "?" + SEPTEMBER).cookie(login(email))).andExpect(status().isForbidden());
            }
            mvc.perform(get(BASE + path + "?" + SEPTEMBER).cookie(login("report-mgmt@example.test"))).andExpect(status().isOk());
        }
    }

    @Test
    void rangeScansHaveSupportingIndexes() {
        assertThat(jdbc.queryForList("select indexname from pg_indexes where tablename = 'commerce_orders'", String.class))
            .contains("ix_commerce_orders_paid_at", "ix_commerce_orders_paid_account", "ix_commerce_orders_coupon_paid");
    }

    // ---- helpers ---------------------------------------------------------

    private static void assertMoney(JsonNode actual, String expected) {
        assertThat(actual.isNumber()).as("number: " + actual).isTrue();
        assertThat(actual.decimalValue()).isEqualByComparingTo(expected);
    }

    private static JsonNode day(JsonNode series, String date) {
        for (JsonNode row : series) if (row.path("periodStart").asText().equals(date)) return row;
        throw new AssertionError("no period " + date);
    }

    private JsonNode call(String pathAndQuery, Cookie staff) throws Exception {
        return json.readTree(mvc.perform(get(BASE + pathAndQuery).cookie(staff)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString());
    }

    private Cookie login(String email) throws Exception {
        String password = email.equals("report-admin@example.test") ? "ReportAdminStrongPass-123" : "ReportStrongPass-123";
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login")
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, "report-csrf-token"))
            .header(AccountCsrfFilter.HEADER_NAME, "report-csrf-token")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", setCookie.substring(start, end));
    }

    private void createStaff(String email, String role) {
        Long staffId = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode("ReportStrongPass-123"));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", staffId, role);
    }

    private long id(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    private long account(String email) {
        return jdbc.queryForObject("""
            insert into customer_accounts(email, normalized_email, password_hash, email_verified_at, status)
            values (?, ?, 'test-hash', now(), 'ACTIVE') returning id
            """, Long.class, email, email);
    }

    private long sku(String product, String skuCode, long brand, long category, BigDecimal livePrice) {
        long productId = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, brand_id, name, is_active, publication_status, published_at, source_revision)
            values (?, ?, ?, ?, true, 'PUBLISHED', now(), 1) returning id
            """, Long.class, "ERP-" + product, product.toLowerCase(), brand, "Live name " + product);
        jdbc.update("insert into catalog_product_categories(product_id, category_id, sort_order, is_primary) values (?, ?, 0, true)",
            productId, category);
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, unit, currency, vat_rate,
                public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, 'default', 'AD', 'TRY', 20, ?, 10, true, 1) returning id
            """, Long.class, productId, "ERP-" + skuCode, skuCode, livePrice);
    }

    private long order(String key, long account, String status, String paidAt, String coupon,
                       String merchandise, String discount, String shipping, String net, String vat, String grand,
                       String createdAt) {
        OffsetDateTime paid = paidAt == null ? null : OffsetDateTime.parse(paidAt);
        OffsetDateTime created = createdAt != null ? OffsetDateTime.parse(createdAt) : (paid == null ? OffsetDateTime.parse("2026-09-15T10:00:00Z") : paid.minusMinutes(10));
        Long cart = jdbc.queryForObject("insert into commerce_carts(customer_account_id, status) values (?, 'ABANDONED') returning id", Long.class, account);
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id, cart_id, shipping_method, terms_version, terms_accepted_at,
                quote_fingerprint, quoted_grand_total, step, expires_at, closed_at)
            values (?, ?, 'STANDARD', 'terms-v1', ?, repeat('d', 64), ?, 'PAYMENT', ?, ?) returning id
            """, Long.class, account, cart, created, new BigDecimal(grand), created.plusMinutes(30), created);
        return jdbc.queryForObject("""
            insert into commerce_orders(order_key, account_id, checkout_draft_id, idempotency_key, status, currency,
                merchandise_gross, discount, shipping_gross, net_total, vat_total, grand_total, coupon_code,
                shipping_method, shipping_address_snapshot, billing_address_snapshot, terms_version, terms_accepted_at,
                quote_fingerprint, reservation_expires_at, paid_at, created_at, updated_at)
            values (?, ?, ?, ?, ?, 'TRY', ?, ?, ?, ?, ?, ?, ?, 'STANDARD', '{}'::jsonb, '{}'::jsonb, 'terms-v1', ?,
                repeat('e', 64), ?, ?, ?, ?) returning id
            """, Long.class, "ord_" + key, account, draft, "idem-" + key, status, new BigDecimal(merchandise),
            new BigDecimal(discount), new BigDecimal(shipping), new BigDecimal(net), new BigDecimal(vat),
            new BigDecimal(grand), coupon, created, created.plusMinutes(30), paid, created, created);
    }

    private void line(long orderId, int lineNo, long skuId, String skuCode, String name, String qty,
                      String original, String discount, String net, String vat, String gross) {
        jdbc.update("""
            insert into commerce_order_lines(order_id, line_no, sku_id, sku_code, product_slug, product_name, quantity,
                unit_gross, vat_rate, original_gross, discount, net, vat, gross)
            values (?, ?, ?, ?, ?, ?, ?, 1.00, 20.00, ?, ?, ?, ?, ?)
            """, orderId, lineNo, skuId, skuCode, skuCode.toLowerCase(), name, new BigDecimal(qty),
            new BigDecimal(original), new BigDecimal(discount), new BigDecimal(net), new BigDecimal(vat), new BigDecimal(gross));
    }

    private void returnRequest(String key, long orderId, String status, int lineNo, String qty) {
        long requestId = jdbc.queryForObject("""
            insert into return_requests(return_key, order_id, request_key, fingerprint, reason, status)
            values (?, ?, ?, repeat('f', 64), 'DAMAGED', ?) returning id
            """, Long.class, "ret_" + key, orderId, "req-" + key, status);
        jdbc.update("insert into return_request_lines(request_id, order_id, line_no, quantity) values (?, ?, ?, ?)",
            requestId, orderId, lineNo, new BigDecimal(qty));
    }
}
