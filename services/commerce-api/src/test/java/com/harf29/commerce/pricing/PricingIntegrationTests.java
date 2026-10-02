package com.harf29.commerce.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class PricingIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired PricingService pricing;
    @Autowired CouponRepository coupons;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void cleanAndSeed() {
        jdbc.update("delete from pricing_coupon_redemptions");
        jdbc.update("delete from marketing_campaigns");
        jdbc.update("delete from pricing_coupons");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_product_attribute_values");
        jdbc.update("delete from catalog_attribute_options");
        jdbc.update("delete from catalog_attributes");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("delete from catalog_brands");

        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('pricing-brand', 'Pricing Brand', 'PRICING-BRAND')
            returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('pricing', 'Pricing', 1, true)
            returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at
            )
            values ('PRICING-P1', 'pricing-product', ?, 'Pricing Product', 'pricing test',
                    true, 'PUBLISHED', now() - interval '1 minute')
            returning id
            """, Long.class, brand);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, product, category);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, unit,
                currency, vat_rate, public_price, stock_quantity, is_active
            )
            values (?, 'PRICING-S1', 'PRICE-100', 'default', 'AD',
                    'TRY', 20.00, 100.00, 100.000, true)
            """, product);
    }

    @Test
    void quoteUsesServerPriceVatAndShipping() {
        var quote = pricing.quote(
            List.of(new PricingService.QuoteLineInput("PRICE-100", new BigDecimal("2"))),
            null
        );

        assertThat(quote.merchandiseGross()).isEqualByComparingTo("200.00");
        assertThat(quote.discount()).isEqualByComparingTo("0.00");
        assertThat(quote.shippingGross()).isEqualByComparingTo("79.90");
        assertThat(quote.lines()).hasSize(1);
        assertThat(quote.lines().getFirst().net()).isEqualByComparingTo("166.67");
        assertThat(quote.lines().getFirst().vat()).isEqualByComparingTo("33.33");
        assertThat(quote.netTotal()).isEqualByComparingTo("233.25");
        assertThat(quote.vatTotal()).isEqualByComparingTo("46.65");
        assertThat(quote.grandTotal()).isEqualByComparingTo("279.90");
    }

    @Test
    void couponDiscountIsCappedAndFreeShippingUsesDiscountedSubtotal() {
        insertCoupon("TEN", "PERCENT", "10.00", 20);
        var quote = pricing.quote(
            List.of(new PricingService.QuoteLineInput("PRICE-100", new BigDecimal("20"))),
            "ten"
        );

        assertThat(quote.merchandiseGross()).isEqualByComparingTo("2000.00");
        assertThat(quote.discount()).isEqualByComparingTo("200.00");
        assertThat(quote.shippingGross()).isEqualByComparingTo("0.00");
        assertThat(quote.grandTotal()).isEqualByComparingTo("1800.00");

        insertCoupon("HUGE", "FIXED", "9999.00", 20);
        var capped = pricing.quote(
            List.of(new PricingService.QuoteLineInput("PRICE-100", BigDecimal.ONE)),
            "HUGE"
        );
        assertThat(capped.discount()).isEqualByComparingTo("100.00");
        assertThat(capped.grandTotal()).isEqualByComparingTo("79.90");
    }


    @Test
    void campaignCouponTargetsOnlyMatchingCategoryAndRequiresActiveCampaign() {
        insertSecondaryProduct();

        long couponId = insertCouponReturningId("CAT10", "PERCENT", "10.00", 20);
        insertCampaign(couponId, "category-campaign", "ACTIVE", "CATEGORY", "pricing");

        var quote = pricing.quote(
            List.of(
                new PricingService.QuoteLineInput("PRICE-100", BigDecimal.ONE),
                new PricingService.QuoteLineInput("OTHER-100", BigDecimal.ONE)
            ),
            "CAT10"
        );

        assertThat(quote.merchandiseGross()).isEqualByComparingTo("200.00");
        assertThat(quote.discount()).isEqualByComparingTo("10.00");
        assertThat(quote.lines().get(0).discount()).isEqualByComparingTo("10.00");
        assertThat(quote.lines().get(1).discount()).isEqualByComparingTo("0.00");

        assertThatThrownBy(() -> pricing.quote(
            List.of(new PricingService.QuoteLineInput("OTHER-100", BigDecimal.ONE)),
            "CAT10"
        )).isInstanceOf(PricingException.class)
            .hasMessageContaining("geçerli değil");

        long pausedCoupon = insertCouponReturningId("PAUSED10", "PERCENT", "10.00", 20);
        insertCampaign(pausedCoupon, "paused-campaign", "PAUSED", "ALL", null);
        assertThatThrownBy(() -> pricing.quote(
            List.of(new PricingService.QuoteLineInput("PRICE-100", BigDecimal.ONE)),
            "PAUSED10"
        )).isInstanceOf(PricingException.class)
            .hasMessageContaining("Kupon geçersiz");
    }

    @Test
    void stockAndQuantityAreValidated() {
        assertThatThrownBy(() -> pricing.quote(
            List.of(new PricingService.QuoteLineInput("PRICE-100", new BigDecimal("101"))),
            null
        )).isInstanceOf(PricingException.class).hasMessageContaining("Yetersiz stok");

        assertThatThrownBy(() -> pricing.quote(
            List.of(new PricingService.QuoteLineInput("PRICE-100", BigDecimal.ZERO)),
            null
        )).isInstanceOf(PricingException.class).hasMessageContaining("Adet");
    }

    @Test
    void duplicateSkuCannotBypassAggregateStockValidation() {
        assertThatThrownBy(() -> pricing.quote(List.of(
            new PricingService.QuoteLineInput("PRICE-100", new BigDecimal("60")),
            new PricingService.QuoteLineInput(" PRICE-100 ", new BigDecimal("60"))
        ), null)).isInstanceOf(PricingException.class).hasMessageContaining("birden fazla");
    }

    @Test
    void couponConsumptionIsIdempotentAndConcurrentLimitIsEnforced() throws Exception {
        insertCoupon("ONCE", "FIXED", "10.00", 1);

        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        var successes = new AtomicInteger();
        Future<?> first = pool.submit(() -> consumeAfter(start, "order-a", successes));
        Future<?> second = pool.submit(() -> consumeAfter(start, "order-b", successes));
        start.countDown();
        first.get();
        second.get();
        pool.shutdown();

        assertThat(successes.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select used_count from pricing_coupons where code = 'ONCE'", Integer.class
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select count(*) from pricing_coupon_redemptions", Long.class
        )).isEqualTo(1L);

        String winningKey = jdbc.queryForObject(
            "select redemption_key from pricing_coupon_redemptions", String.class
        );
        var same = coupons.consume("ONCE", winningKey);
        assertThat(same.code()).isEqualTo("ONCE");
        assertThat(jdbc.queryForObject(
            "select used_count from pricing_coupons where code = 'ONCE'", Integer.class
        )).isEqualTo(1);
    }

    @Test
    void concurrentSameRedemptionKeyIsIdempotent() throws Exception {
        insertCoupon("SAME", "FIXED", "10.00", 1);

        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        var successes = new AtomicInteger();
        Future<?> first = pool.submit(() -> consumeCodeAfter(start, "SAME", "order-same", successes));
        Future<?> second = pool.submit(() -> consumeCodeAfter(start, "SAME", "order-same", successes));
        start.countDown();
        first.get();
        second.get();
        pool.shutdown();

        assertThat(successes.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject(
            "select used_count from pricing_coupons where code = 'SAME'", Integer.class
        )).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select count(*) from pricing_coupon_redemptions where redemption_key = 'order-same'", Long.class
        )).isEqualTo(1L);
    }

    @Test
    void centAllocationNeverCreatesNegativeDiscountsAndReconcilesTaxes() {
        jdbc.update("update catalog_skus set public_price = 1.00 where sku_code = 'PRICE-100'");
        for (int i = 1; i < 6; i++) {
            jdbc.update("""
                insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key,
                    unit, currency, vat_rate, public_price, stock_quantity, is_active)
                select product_id, ?, ?, ?, unit, currency, ?, 1.00, 100, true
                from catalog_skus where sku_code = 'PRICE-100'
                """, "ROUND-" + i, "ROUND-" + i, "round-" + i, i % 2 == 0 ? 10 : 20);
        }
        var lines = new java.util.ArrayList<PricingService.QuoteLineInput>();
        lines.add(new PricingService.QuoteLineInput("PRICE-100", BigDecimal.ONE));
        for (int i = 1; i < 6; i++) {
            lines.add(new PricingService.QuoteLineInput("ROUND-" + i, BigDecimal.ONE));
        }
        // Exercise every possible discount cent, including full discount.
        for (int cents = 1; cents <= 600; cents++) {
            String code = "ROUND" + cents;
            insertCoupon(code, "FIXED", BigDecimal.valueOf(cents, 2).toPlainString(), 10);
            var quote = pricing.quote(lines, code);
            assertThat(quote.lines()).allSatisfy(line -> {
                assertThat(line.discount()).isBetween(BigDecimal.ZERO, line.originalGross());
                assertThat(line.gross()).isEqualByComparingTo(line.originalGross().subtract(line.discount()));
                assertThat(line.net().add(line.vat())).isEqualByComparingTo(line.gross());
            });
            assertThat(quote.lines().stream().map(PricingService.QuoteLine::discount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(quote.discount());
            assertThat(quote.netTotal().add(quote.vatTotal())).isEqualByComparingTo(quote.grandTotal());
        }
    }

    @Test
    void concurrentSameKeyWithRemainingUsesDoesNotAbortTransaction() throws Exception {
        insertCoupon("MULTI", "FIXED", "10.00", 10);
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        var successes = new AtomicInteger();
        try (var blocker = jdbc.getDataSource().getConnection()) {
            blocker.setAutoCommit(false);
            try (var statement = blocker.createStatement()) {
                statement.executeQuery("select id from pricing_coupons where code = 'MULTI' for update");
            }
            Future<?> first = pool.submit(() -> consumeCodeAfter(start, "MULTI", "multi-key", successes));
            Future<?> second = pool.submit(() -> consumeCodeAfter(start, "MULTI", "multi-key", successes));
            start.countDown();
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
            int waiting = 0;
            while (System.nanoTime() < deadline) {
                waiting = jdbc.queryForObject("""
                    select count(*) from pg_stat_activity
                    where datname = current_database() and wait_event_type = 'Lock'
                      and query like '%pricing_coupons%'
                    """, Integer.class);
                if (waiting >= 2) break;
                Thread.sleep(10);
            }
            blocker.commit();
            assertThat(waiting).as("both contenders read the absent key before taking the coupon lock")
                .isGreaterThanOrEqualTo(2);
            first.get(10, java.util.concurrent.TimeUnit.SECONDS);
            second.get(10, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(successes.get()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select used_count from pricing_coupons where code = 'MULTI'",
            Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from pricing_coupon_redemptions where redemption_key = 'multi-key'",
            Integer.class)).isEqualTo(1);
    }

    @Test
    void targetedCouponAllocatesEveryCentOnlyToEligibleLines() {
        insertSecondaryProduct();
        jdbc.update("update catalog_skus set public_price=1 where sku_code='PRICE-100'");
        jdbc.update("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,public_price,stock_quantity,is_active)
            select product_id,'TARGET-'||n,'TARGET-'||n,'target-'||n,case when n=6 then 0 else 1 end,100,true
            from catalog_skus cross join generate_series(1,6) n where sku_code='PRICE-100'
            """);
        var lines=new java.util.ArrayList<PricingService.QuoteLineInput>();
        lines.add(new PricingService.QuoteLineInput("OTHER-100",BigDecimal.ONE));
        lines.add(new PricingService.QuoteLineInput("PRICE-100",BigDecimal.ONE));
        for(int n=1;n<=6;n++) lines.add(new PricingService.QuoteLineInput("TARGET-"+n,BigDecimal.ONE));
        for(int cents=1;cents<=600;cents++) {
            String code="TARGET"+cents;
            long coupon=insertCouponReturningId(code,"FIXED",BigDecimal.valueOf(cents,2).toPlainString(),10);
            insertCampaign(coupon,"target-"+cents,"ACTIVE","CATEGORY","pricing");
            var quote=pricing.quote(lines,code);
            assertThat(quote.lines().getFirst().discount()).isEqualByComparingTo("0");
            assertThat(quote.lines().getLast().discount()).isEqualByComparingTo("0");
            assertThat(quote.lines()).allSatisfy(line -> assertThat(line.discount()).isBetween(BigDecimal.ZERO,line.originalGross()));
            assertThat(quote.lines().stream().map(PricingService.QuoteLine::discount).reduce(BigDecimal.ZERO,BigDecimal::add))
                .isEqualByComparingTo(BigDecimal.valueOf(cents,2));
            assertThat(quote.netTotal().add(quote.vatTotal())).isEqualByComparingTo(quote.grandTotal());
        }
    }

    private void consumeAfter(CountDownLatch start, String key, AtomicInteger successes) {
        try {
            start.await();
            coupons.consume("ONCE", key);
            successes.incrementAndGet();
        } catch (PricingException expected) {
            // One contender must lose the single-use coupon race.
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(interrupted);
        }
    }

    private void consumeCodeAfter(CountDownLatch start, String code, String key, AtomicInteger successes) {
        try {
            start.await();
            coupons.consume(code, key);
            successes.incrementAndGet();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(interrupted);
        }
    }


    private long insertCouponReturningId(String code, String type, String value, int maxUses) {
        Long id = jdbc.queryForObject("""
            insert into pricing_coupons(
                code, discount_type, discount_value, starts_at, ends_at, max_uses, is_active
            )
            values (?, ?, ?, ?, ?, ?, true)
            returning id
            """,
            Long.class,
            code,
            type,
            new BigDecimal(value),
            OffsetDateTime.now().minusMinutes(5),
            OffsetDateTime.now().plusHours(1),
            maxUses
        );
        return id == null ? 0L : id;
    }

    private void insertCampaign(
        long couponId,
        String slug,
        String status,
        String targetScope,
        String targetKey
    ) {
        jdbc.update("""
            insert into marketing_campaigns(
                name, slug, status, coupon_id, banner_text,
                target_scope, target_key, starts_at, ends_at
            )
            values (?, ?, ?, ?, 'Test kampanya', ?, ?, now() - interval '5 minutes', now() + interval '1 hour')
            """,
            slug,
            slug,
            status,
            couponId,
            targetScope,
            targetKey
        );
    }

    private void insertSecondaryProduct() {
        Long brandId = jdbc.queryForObject(
            "select id from catalog_brands where slug = 'pricing-brand'",
            Long.class
        );
        Long categoryId = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('other', 'Other', 2, true)
            returning id
            """, Long.class);
        Long productId = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at
            )
            values ('PRICING-P2', 'other-product', ?, 'Other Product', 'other test',
                    true, 'PUBLISHED', now() - interval '1 minute')
            returning id
            """, Long.class, brandId);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, productId, categoryId);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, unit,
                currency, vat_rate, public_price, stock_quantity, is_active
            )
            values (?, 'PRICING-S2', 'OTHER-100', 'default', 'AD',
                    'TRY', 20.00, 100.00, 100.000, true)
            """, productId);
    }

    private void insertCoupon(String code, String type, String value, int maxUses) {
        jdbc.update("""
            insert into pricing_coupons(
                code, discount_type, discount_value, starts_at, ends_at, max_uses, is_active
            )
            values (?, ?, ?, ?, ?, ?, true)
            """,
            code,
            type,
            new BigDecimal(value),
            OffsetDateTime.now().minusMinutes(5),
            OffsetDateTime.now().plusHours(1),
            maxUses
        );
    }
}
