package com.harf29.commerce.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.order.PaymentDomainService.CaptureOutcome;
import com.harf29.commerce.order.ReconciliationRepository.Job;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class OrderDomainIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.expose-test-tokens", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_session");
        registry.add("account.cookie-secure", () -> "false");
        registry.add("cart.cookie-name", () -> "29harf_cart");
        registry.add("cart.cookie-secure", () -> "false");
        registry.add("checkout.terms-version", () -> "terms-order-test-v1");
        registry.add("checkout.draft-ttl-hours", () -> "24");
        registry.add("order.reservation-ttl-minutes", () -> "15");
        registry.add("order.reservation-expiry.worker.initial-delay-ms", () -> "3600000");
        registry.add("order.reconciliation-base-backoff-seconds", () -> "1");
        registry.add("order.reconciliation-max-backoff-seconds", () -> "8");
        registry.add("order.reconciliation-max-attempts", () -> "3");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderService orders;
    @Autowired PaymentDomainService paymentDomain;
    @Autowired ReservationExpiryService expiryService;
    @Autowired ReconciliationQueueService reconciliationQueue;
    @Autowired ReconciliationRepository reconciliationRepository;
    @Autowired PaymentAttemptRepository paymentAttempts;
    @Autowired OrderRepository orderRepository;
    @Autowired com.harf29.commerce.pricing.PricingService pricing;
    @Autowired ReservationExpiryScheduledWorker expiryWorker;

    @BeforeEach
    void cleanAndSeed() {
        jdbc.update("delete from payment_reconciliation_jobs");
        jdbc.update("delete from payment_attempts");
        jdbc.update("delete from inventory_reservations");
        jdbc.update("delete from commerce_order_events");
        jdbc.update("delete from commerce_shipments");
        jdbc.update("delete from commerce_order_promotions");
        jdbc.update("delete from commerce_order_lines");
        jdbc.update("delete from commerce_orders");
        jdbc.update("delete from pricing_promotions");
        jdbc.update("delete from checkout_drafts");
        jdbc.update("delete from commerce_cart_items");
        jdbc.update("delete from commerce_carts");
        jdbc.update("delete from customer_favorites");
        jdbc.update("delete from customer_addresses");
        jdbc.update("delete from customer_account_tokens");
        jdbc.update("delete from customer_sessions");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from customer_accounts");
        jdbc.update("delete from pricing_coupon_redemptions");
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
        seedProduct("ORDER-SKU-1", "100.00", "10.000");
    }

    @Test
    void idempotencyAndSnapshotsRemainStableAfterSourceChanges() throws Exception {
        ReadyCustomer customer = readyCustomer(
            "snapshot@example.test",
            "SnapshotPass-123",
            "Snapshot Mahallesi 13"
        );

        var first = orders.prepare(customer.accountId(), "order-snapshot-key-0001");
        var replay = orders.prepare(customer.accountId(), "order-snapshot-key-0001");

        assertThat(replay.orderKey()).isEqualTo(first.orderKey());
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(jdbc.queryForObject(
            "select count(*) from commerce_orders where account_id = ?",
            Long.class,
            customer.accountId()
        )).isEqualTo(1L);

        BigDecimal snapPriceBefore = jdbc.queryForObject("""
            select unit_gross
            from commerce_order_lines l
            join commerce_orders o on o.id = l.order_id
            where o.order_key = ?
            """, BigDecimal.class, first.orderKey());
        String addressSnapshotBefore = jdbc.queryForObject("""
            select shipping_address_snapshot::text
            from commerce_orders
            where order_key = ?
            """, String.class, first.orderKey());

        jdbc.update("""
            update catalog_skus
            set public_price = 999.00, stock_quantity = 99.000, updated_at = now()
            where sku_code = 'ORDER-SKU-1'
            """);
        jdbc.update("""
            update customer_addresses
            set address_line1 = 'Sonradan Değişen Adres', updated_at = now()
            where id = ?
            """, customer.addressId());

        BigDecimal snapPriceAfter = jdbc.queryForObject("""
            select unit_gross
            from commerce_order_lines l
            join commerce_orders o on o.id = l.order_id
            where o.order_key = ?
            """, BigDecimal.class, first.orderKey());
        String addressSnapshotAfter = jdbc.queryForObject("""
            select shipping_address_snapshot::text
            from commerce_orders
            where order_key = ?
            """, String.class, first.orderKey());

        assertThat(snapPriceBefore).isEqualByComparingTo("100.00");
        assertThat(snapPriceAfter).isEqualByComparingTo("100.00");
        assertThat(addressSnapshotBefore).contains("Snapshot Mahallesi 13");
        assertThat(addressSnapshotAfter).isEqualTo(addressSnapshotBefore);
        assertThat(addressSnapshotAfter).doesNotContain("Sonradan Değişen Adres");

        assertThatThrownBy(() ->
            orders.prepare(customer.accountId(), "different-key-for-same-checkout")
        ).isInstanceOf(OrderException.class)
            .hasMessageContaining("zaten aktif");
    }

    @Test
    void automaticPromotionIsSnapshottedOnOrderAndLinesAndSurvivesRuleEdits() throws Exception {
        jdbc.update("""
            insert into pricing_promotions(name, promo_type, target_scope, percent_off, starts_at, ends_at,
                                           is_active, priority, stackable_with_coupon)
            values ('Kategori %20 indirim', 'PERCENT_OFF', 'CATEGORY', 20.00,
                    now() - interval '1 hour', now() + interval '1 day', true, 1, false)
            """);
        jdbc.update("""
            insert into pricing_promotion_targets(promotion_id, target_key)
            select id, 'order-category' from pricing_promotions
            """);
        ReadyCustomer customer = readyCustomer("promo-order@example.test", "PromoPass-123", "Promo Mahallesi 13");

        var first = orders.prepare(customer.accountId(), "order-promo-key-0001");
        var replay = orders.prepare(customer.accountId(), "order-promo-key-0001");
        assertThat(replay.orderKey()).isEqualTo(first.orderKey());

        var order = jdbc.queryForMap("""
            select discount, promotion_discount, grand_total, merchandise_gross
            from commerce_orders where order_key = ?
            """, first.orderKey());
        assertThat((BigDecimal) order.get("merchandise_gross")).isEqualByComparingTo("100.00");
        assertThat((BigDecimal) order.get("discount")).isEqualByComparingTo("20.00");
        assertThat((BigDecimal) order.get("promotion_discount")).isEqualByComparingTo("20.00");
        assertThat((BigDecimal) order.get("grand_total")).isEqualByComparingTo("159.90");

        var line = jdbc.queryForMap("""
            select l.promotion_id, l.promotion_name, l.promotion_discount, l.discount, l.gross, l.original_gross
            from commerce_order_lines l join commerce_orders o on o.id = l.order_id where o.order_key = ?
            """, first.orderKey());
        long promotionId = jdbc.queryForObject("select id from pricing_promotions", Long.class);
        assertThat(((Number) line.get("promotion_id")).longValue()).isEqualTo(promotionId);
        assertThat(line.get("promotion_name")).isEqualTo("Kategori %20 indirim");
        assertThat((BigDecimal) line.get("promotion_discount")).isEqualByComparingTo("20.00");
        assertThat((BigDecimal) line.get("gross")).isEqualByComparingTo("80.00");
        assertThat(jdbc.queryForObject(
            "select count(*) from commerce_order_promotions op join commerce_orders o on o.id = op.order_id where o.order_key = ?",
            Long.class, first.orderKey())).isEqualTo(1L);

        // Later rule edits never rewrite history.
        jdbc.update("update pricing_promotions set name = 'Yeni ad', percent_off = 50.00, is_active = false");
        assertThat(jdbc.queryForObject(
            "select promotion_name from commerce_order_promotions op join commerce_orders o on o.id = op.order_id where o.order_key = ?",
            String.class, first.orderKey())).isEqualTo("Kategori %20 indirim");
        assertThat(jdbc.queryForObject(
            "select op.discount from commerce_order_promotions op join commerce_orders o on o.id = op.order_id where o.order_key = ?",
            BigDecimal.class, first.orderKey())).isEqualByComparingTo("20.00");
    }

    @Test
    void preparingOrderConsumesCouponOnceAndReplayDoesNotDoubleCount() throws Exception {
        jdbc.update("""
            insert into pricing_coupons(
                code, discount_type, discount_value, starts_at, ends_at,
                max_uses, used_count, is_active
            )
            values ('ORDER10', 'PERCENT', 10.00, now() - interval '5 minutes',
                    now() + interval '1 hour', 1, 0, true)
            """);

        ReadyCustomer customer = readyCustomer(
            "coupon-order@example.test",
            "CouponPass-123",
            "Coupon Mahallesi 13"
        );

        mvc.perform(
            put("/api/v1/checkout/delivery")
                .cookie(sessionCookie(customer.session()), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new DeliverySelection("STANDARD", "ORDER10")))
        ).andExpect(status().isOk());

        mvc.perform(
            post("/api/v1/checkout/terms")
                .cookie(sessionCookie(customer.session()), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TermsAcceptance(
                    "terms-order-test-v1",
                    true
                )))
        ).andExpect(status().isOk());

        var prepared = orders.prepare(customer.accountId(), "coupon-order-key-0001");
        assertThat(prepared.grandTotal()).isEqualByComparingTo("169.90");
        assertThat(jdbc.queryForObject(
            "select used_count from pricing_coupons where code = 'ORDER10'",
            Integer.class
        )).isEqualTo(1);

        var replay = orders.prepare(customer.accountId(), "coupon-order-key-0001");
        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(jdbc.queryForObject(
            "select used_count from pricing_coupons where code = 'ORDER10'",
            Integer.class
        )).isEqualTo(1);
    }

    @Test
    void lastUnitCannotBeReservedByTwoConcurrentBuyers() throws Exception {
        jdbc.update("""
            update catalog_skus
            set stock_quantity = 1.000
            where sku_code = 'ORDER-SKU-1'
            """);

        ReadyCustomer first = readyCustomer(
            "race-a@example.test",
            "RacePassA-123",
            "Race A 13"
        );
        ReadyCustomer second = readyCustomer(
            "race-b@example.test",
            "RacePassB-123",
            "Race B 13"
        );

        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        var successes = new AtomicInteger();
        var conflicts = new AtomicInteger();

        Future<?> one = pool.submit(() ->
            prepareAfter(start, first.accountId(), "race-order-a-0001", successes, conflicts)
        );
        Future<?> two = pool.submit(() ->
            prepareAfter(start, second.accountId(), "race-order-b-0001", successes, conflicts)
        );
        start.countDown();
        one.get();
        two.get();
        pool.shutdown();

        assertThat(successes.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
            select count(*)
            from inventory_reservations
            where status = 'HELD' and expires_at > now()
            """, Long.class)).isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
            select coalesce(sum(quantity), 0)
            from inventory_reservations
            where status = 'HELD' and expires_at > now()
            """, BigDecimal.class)).isEqualByComparingTo("1.000");
    }

    @Test
    void timelyCapturePaysOrderAndConsumesReservation() throws Exception {
        ReadyCustomer customer = readyCustomer(
            "paid@example.test",
            "PaidPass-123",
            "Paid Mahallesi 13"
        );
        var prepared = orders.prepare(customer.accountId(), "paid-order-key-0001");

        CaptureOutcome outcome = paymentDomain.recordCapture(
            prepared.paymentAttemptKey(),
            "TEST_PROVIDER",
            "provider-paid-1",
            "capture-paid-1",
            prepared.grandTotal(),
            "TRY"
        );

        assertThat(outcome.orderStatus()).isEqualTo("PAID");
        assertThat(outcome.paymentStatus()).isEqualTo("CAPTURED");
        assertThat(outcome.reconciliationRequired()).isFalse();
        assertThat(jdbc.queryForObject("""
            select count(*) from inventory_reservations
            where order_id = (select id from commerce_orders where order_key = ?)
              and status = 'CONSUMED'
            """, Long.class, prepared.orderKey())).isEqualTo(1L);
        assertThat(jdbc.queryForObject(
            "select stock_quantity from catalog_skus where sku_code = 'ORDER-SKU-1'",
            BigDecimal.class
        )).isEqualByComparingTo("9.000");

        CaptureOutcome replay = paymentDomain.recordCapture(
            prepared.paymentAttemptKey(),
            "TEST_PROVIDER",
            "provider-paid-1",
            "capture-paid-1",
            prepared.grandTotal(),
            "TRY"
        );
        assertThat(replay.idempotentReplay()).isTrue();
    }

    @Test
    void expiredReservationWithLateCaptureMovesToPaymentReviewAndRetryQueue() throws Exception {
        ReadyCustomer customer = readyCustomer(
            "late@example.test",
            "LatePass-123",
            "Late Mahallesi 13"
        );
        var prepared = orders.prepare(customer.accountId(), "late-order-key-0001");

        jdbc.update("""
            update inventory_reservations
            set expires_at = now() - interval '1 minute'
            where order_id = (select id from commerce_orders where order_key = ?)
            """, prepared.orderKey());
        jdbc.update("""
            update commerce_orders
            set reservation_expires_at = now() - interval '1 minute'
            where order_key = ?
            """, prepared.orderKey());

        assertThat(expiryService.expireDue(50)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
            "select status from commerce_orders where order_key = ?",
            String.class,
            prepared.orderKey()
        )).isEqualTo("EXPIRED");

        CaptureOutcome late = paymentDomain.recordCapture(
            prepared.paymentAttemptKey(),
            "TEST_PROVIDER",
            "provider-late-1",
            "capture-late-1",
            prepared.grandTotal(),
            "TRY"
        );

        assertThat(late.orderStatus()).isEqualTo("PAYMENT_REVIEW");
        assertThat(jdbc.queryForObject("select count(*) from invoice_preparations", Integer.class)).isZero();
        assertThat(late.paymentStatus()).isEqualTo("LATE_CAPTURED");
        assertThat(late.reconciliationRequired()).isTrue();

        long attemptId = paymentAttempts.findByKey(prepared.paymentAttemptKey())
            .orElseThrow().id();
        Job queued = reconciliationRepository.findByAttempt(attemptId).orElseThrow();
        assertThat(queued.status()).isEqualTo("PENDING");

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Job claimed = reconciliationQueue.claimNext(now.plusMinutes(1));
        assertThat(claimed).isNotNull();
        assertThat(claimed.status()).isEqualTo("PROCESSING");
        assertThat(claimed.attempts()).isEqualTo(1);

        reconciliationQueue.fail(claimed, "refund provider temporarily unavailable", now);
        Job retry = reconciliationRepository.findByAttempt(attemptId).orElseThrow();
        assertThat(retry.status()).isEqualTo("RETRY");
        assertThat(retry.nextAttemptAt()).isAfter(now);

        Job claimedAgain = reconciliationQueue.claimNext(now.plusMinutes(10));
        assertThat(claimedAgain).isNotNull();
        reconciliationQueue.complete(claimedAgain.id());
        assertThat(reconciliationRepository.findByAttempt(attemptId).orElseThrow().status())
            .isEqualTo("DONE");
    }

    @Test
    void scheduledWorkerExpiresDueOrderAndReleasesCouponExactlyOnce() throws Exception {
        var prepared = prepareCouponOrder("worker-coupon@example.test", "worker-coupon-key-0001");
        assertThat(couponUsedCount()).isEqualTo(1);

        // Not yet due: the worker must leave it alone.
        expiryWorker.poll();
        assertThat(orderStatus(prepared.orderKey())).isEqualTo("AWAITING_PAYMENT");
        assertThat(couponUsedCount()).isEqualTo(1);

        backdateReservation(prepared.orderKey());
        expiryWorker.poll();
        assertThat(orderStatus(prepared.orderKey())).isEqualTo("EXPIRED");
        assertThat(couponUsedCount()).isZero();
        assertThat(jdbc.queryForObject("""
            select count(*) from notification_outbox
            where template_key = 'ORDER_EXPIRED' and payload ->> 'orderKey' = ?
            """, Long.class, prepared.orderKey())).isEqualTo(1L);

        // Retry / second instance must not decrement again.
        expiryWorker.poll();
        assertThat(couponUsedCount()).isZero();

        // The customer can order the same checkout again after expiry.
        assertThat(orderRepository.findActiveByCheckout(
            jdbc.queryForObject("select checkout_draft_id from commerce_orders where order_key = ?",
                Long.class, prepared.orderKey())
        )).isEmpty();
    }

    @Test
    void couponReleaseNeverGoesBelowZeroAndIsIdempotent() throws Exception {
        var prepared = prepareCouponOrder("release-coupon@example.test", "release-coupon-key-0001");
        backdateReservation(prepared.orderKey());
        assertThat(expiryService.expireDue(50)).isEqualTo(1);
        assertThat(couponUsedCount()).isZero();

        jdbc.update("update pricing_coupons set used_count = 0 where code = 'ORDER10'");
        assertThat(pricing.releaseCoupon("order:" + prepared.orderKey())).isFalse();
        assertThat(couponUsedCount()).isZero();
        assertThat(pricing.releaseCoupon("order:does-not-exist")).isFalse();
    }

    @Test
    void capturingPaymentEnqueuesSearchReindexForProduct() throws Exception {
        ReadyCustomer customer = readyCustomer(
            "search-stock@example.test",
            "SearchPass-123",
            "Search Mahallesi 13"
        );
        var prepared = orders.prepare(customer.accountId(), "search-stock-key-0001");
        jdbc.update("delete from search_index_outbox");

        paymentDomain.recordCapture(
            prepared.paymentAttemptKey(), "TEST_PROVIDER", "provider-search-1",
            "capture-search-1", prepared.grandTotal(), "TRY"
        );

        assertThat(jdbc.queryForObject("""
            select count(*) from search_index_outbox o
            join catalog_skus s on s.product_id = o.product_id
            where s.sku_code = 'ORDER-SKU-1' and o.status = 'READY'
            """, Long.class)).isEqualTo(1L);
    }

    @Test
    void paidOrderIsNeverDowngradedToPaymentReview() throws Exception {
        ReadyCustomer customer = readyCustomer(
            "no-downgrade@example.test",
            "NoDowngrade-123",
            "Downgrade Mahallesi 13"
        );
        var prepared = orders.prepare(customer.accountId(), "no-downgrade-key-0001");
        paymentDomain.recordCapture(
            prepared.paymentAttemptKey(), "TEST_PROVIDER", "provider-nd-1",
            "capture-nd-1", prepared.grandTotal(), "TRY"
        );
        long orderId = jdbc.queryForObject(
            "select id from commerce_orders where order_key = ?", Long.class, prepared.orderKey());

        assertThat(orderRepository.markPaymentReview(orderId, OffsetDateTime.now(ZoneOffset.UTC)))
            .isFalse();
        assertThat(orderStatus(prepared.orderKey())).isEqualTo("PAID");

        // Legitimate late-payment path still works for an expired order.
        jdbc.update("update commerce_orders set status = 'EXPIRED' where id = ?", orderId);
        assertThat(orderRepository.markPaymentReview(orderId, OffsetDateTime.now(ZoneOffset.UTC)))
            .isTrue();
        assertThat(orderStatus(prepared.orderKey())).isEqualTo("PAYMENT_REVIEW");
    }

    private com.harf29.commerce.order.OrderService.PreparedOrder prepareCouponOrder(
        String email,
        String idempotencyKey
    ) throws Exception {
        jdbc.update("""
            insert into pricing_coupons(
                code, discount_type, discount_value, starts_at, ends_at,
                max_uses, used_count, is_active
            )
            values ('ORDER10', 'PERCENT', 10.00, now() - interval '5 minutes',
                    now() + interval '1 hour', 5, 0, true)
            """);
        ReadyCustomer customer = readyCustomer(email, "CouponPass-123", "Coupon Mahallesi 13");
        mvc.perform(
            put("/api/v1/checkout/delivery")
                .cookie(sessionCookie(customer.session()), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new DeliverySelection("STANDARD", "ORDER10")))
        ).andExpect(status().isOk());
        mvc.perform(
            post("/api/v1/checkout/terms")
                .cookie(sessionCookie(customer.session()), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TermsAcceptance("terms-order-test-v1", true)))
        ).andExpect(status().isOk());
        return orders.prepare(customer.accountId(), idempotencyKey);
    }

    private int couponUsedCount() {
        return jdbc.queryForObject(
            "select used_count from pricing_coupons where code = 'ORDER10'", Integer.class);
    }

    private String orderStatus(String orderKey) {
        return jdbc.queryForObject(
            "select status from commerce_orders where order_key = ?", String.class, orderKey);
    }

    private void backdateReservation(String orderKey) {
        jdbc.update("""
            update inventory_reservations set expires_at = now() - interval '1 minute'
            where order_id = (select id from commerce_orders where order_key = ?)
            """, orderKey);
        jdbc.update("""
            update commerce_orders set reservation_expires_at = now() - interval '1 minute'
            where order_key = ?
            """, orderKey);
    }

    @Test
    void captureRejectsWrongAmountOrCurrency() throws Exception {
        ReadyCustomer customer = readyCustomer(
            "amount@example.test",
            "AmountPass-123",
            "Amount Mahallesi 13"
        );
        var prepared = orders.prepare(customer.accountId(), "amount-order-key-0001");

        assertThatThrownBy(() -> paymentDomain.recordCapture(
            prepared.paymentAttemptKey(),
            "TEST_PROVIDER",
            "provider-wrong-1",
            "capture-wrong-1",
            prepared.grandTotal().add(BigDecimal.ONE),
            "TRY"
        )).isInstanceOf(OrderException.class)
            .hasMessageContaining("tutarı");

        assertThatThrownBy(() -> paymentDomain.recordCapture(
            prepared.paymentAttemptKey(),
            "TEST_PROVIDER",
            "provider-wrong-2",
            "capture-wrong-2",
            prepared.grandTotal(),
            "USD"
        )).isInstanceOf(OrderException.class)
            .hasMessageContaining("para birimi");
    }

    @Autowired com.harf29.commerce.checkout.CheckoutService checkoutService;
    @Autowired com.harf29.commerce.invoicing.InvoicePreparationService invoices;

    @Test
    void billingProfileIsValidatedSnapshottedAndPreparedExactlyOnce() throws Exception {
        ReadyCustomer customer = readyCustomer("billing@example.test", "BillingPass-123", "Fatura test adresi");
        var profile = new com.harf29.commerce.invoicing.BillingProfile("BUSINESS", "Test Şirketi", "Test Vergi Dairesi", "1234567890");
        var invalid = java.util.Map.of("shippingAddressId", customer.addressId(), "billingAddressId", customer.addressId(),
            "billingProfile", java.util.Map.of("type", "BUSINESS", "companyName", "Eksik firma"));
        mvc.perform(put("/api/v1/checkout/addresses").cookie(sessionCookie(customer.session()), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(invalid))).andExpect(status().isBadRequest());
        var body = java.util.Map.of("shippingAddressId", customer.addressId(), "billingAddressId", customer.addressId(), "billingProfile", profile);
        mvc.perform(put("/api/v1/checkout/addresses").cookie(sessionCookie(customer.session()))
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isForbidden());
        MvcResult saved = mvc.perform(put("/api/v1/checkout/addresses").cookie(sessionCookie(customer.session()), csrfCookie())
            .header(AccountCsrfFilter.HEADER_NAME, csrfToken()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(body))).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(saved.getResponse().getContentAsString()).path("billingProfile").path("companyName").asText()).isEqualTo("Test Şirketi");
        checkoutService.saveDelivery(customer.accountId(), "STANDARD", null);
        checkoutService.acceptTerms(customer.accountId(), "terms-order-test-v1", true);
        var prepared = orders.prepare(customer.accountId(), "invoice-snapshot-test-01");
        Long id = jdbc.queryForObject("select id from commerce_orders where order_key = ?", Long.class, prepared.orderKey());
        assertThatThrownBy(() -> invoices.preparePaid(id, null)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        checkoutService.saveAddresses(customer.accountId(), customer.addressId(), customer.addressId(), com.harf29.commerce.invoicing.BillingProfile.individual());
        assertThat(jdbc.queryForObject("select billing_profile_snapshot->>'companyName' from commerce_orders where id = ?", String.class, id)).isEqualTo("Test Şirketi");
        assertThat(checkoutService.get(customer.accountId()).billingProfile().type()).isEqualTo("INDIVIDUAL");
        paymentDomain.recordCapture(prepared.paymentAttemptKey(), "TEST_PROVIDER", "invoice-provider-1", "invoice-capture-1", prepared.grandTotal(), "TRY");
        paymentDomain.recordCapture(prepared.paymentAttemptKey(), "TEST_PROVIDER", "invoice-provider-1", "invoice-capture-1", prepared.grandTotal(), "TRY");
        invoices.preparePaid(id, null);
        assertThat(jdbc.queryForObject("select count(*) from invoice_preparations where order_id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'INVOICE_PREPARED' and target_key = ?", Integer.class, prepared.orderKey())).isEqualTo(1);
        assertThat(invoices.customerStatus(id).status()).isEqualTo("WAITING_PROVIDER");
        assertThat(invoices.customerStatus(id).documentAvailable()).isFalse();
        Session other = registerVerifyAndLogin("billing-other@example.test", "OtherBillingPass-123");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/account/orders/" + prepared.orderKey())
            .cookie(sessionCookie(other))).andExpect(status().isNotFound());
        MvcResult own = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/account/orders/" + prepared.orderKey())
            .cookie(sessionCookie(customer.session()))).andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(own.getResponse().getContentAsString()).path("invoice").path("documentAvailable").asBoolean()).isFalse();
        assertThat(own.getResponse().getContentAsString()).doesNotContain("1234567890");
    }

    @Test
    void concurrentPreparationAndHistoricalMissingInformationStaySafe() throws Exception {
        ReadyCustomer customer = readyCustomer("legacy-invoice@example.test", "LegacyInvoicePass-123", "Eski fatura test adresi");
        var order = orders.prepare(customer.accountId(), "legacy-invoice-test-01");
        Long id = jdbc.queryForObject("select id from commerce_orders where order_key = ?", Long.class, order.orderKey());
        // Simulate a paid order imported before V12; never infer its profile from today's customer data.
        jdbc.update("update commerce_orders set status='PAID', billing_profile_snapshot=null where id=?", id);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> invoices.preparePaid(id, null));
            var b = executor.submit(() -> invoices.preparePaid(id, null));
            a.get(); b.get();
        }
        assertThat(invoices.customerStatus(id).status()).isEqualTo("NEEDS_INFORMATION");
        assertThat(jdbc.queryForObject("select count(*) from invoice_preparations where order_id=?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select billing_profile_snapshot::text from commerce_orders where id=?", String.class, id)).isNull();
    }

    private ReadyCustomer readyCustomer(
        String email,
        String password,
        String addressLine
    ) throws Exception {
        Session session = registerVerifyAndLogin(email, password);
        long accountId = jdbc.queryForObject(
            "select id from customer_accounts where email = ?",
            Long.class,
            email
        );
        long addressId = createAddress(session, addressLine);

        mvc.perform(
            post("/api/v1/cart/items")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new CartItem("ORDER-SKU-1", 1)))
        ).andExpect(status().isOk());

        mvc.perform(
            put("/api/v1/checkout/addresses")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddressSelection(addressId, addressId)))
        ).andExpect(status().isOk());

        mvc.perform(
            put("/api/v1/checkout/delivery")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new DeliverySelection("STANDARD", null)))
        ).andExpect(status().isOk());

        mvc.perform(
            post("/api/v1/checkout/terms")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TermsAcceptance(
                    "terms-order-test-v1",
                    true
                )))
        ).andExpect(status().isOk());

        return new ReadyCustomer(accountId, addressId, session);
    }

    private void prepareAfter(
        CountDownLatch start,
        long accountId,
        String key,
        AtomicInteger successes,
        AtomicInteger conflicts
    ) {
        try {
            start.await();
            orders.prepare(accountId, key);
            successes.incrementAndGet();
        } catch (OrderException expected) {
            conflicts.incrementAndGet();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(interrupted);
        }
    }

    private long createAddress(Session session, String addressLine) throws Exception {
        MvcResult created = mvc.perform(
            post("/api/v1/account/addresses")
                .cookie(sessionCookie(session), csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new AddressPayload(
                    "Ev",
                    "N13 Test Kullanıcı",
                    "+90 555 000 1313",
                    addressLine,
                    null,
                    "Konak",
                    "İzmir",
                    "35000",
                    true,
                    true
                )))
        ).andExpect(status().isCreated()).andReturn();

        return json.readTree(created.getResponse().getContentAsString()).path("id").asLong();
    }

    private Session registerVerifyAndLogin(String email, String password) throws Exception {
        MvcResult registered = mvc.perform(
            post("/api/v1/account/register")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isCreated()).andReturn();

        String verification = json.readTree(registered.getResponse().getContentAsString())
            .path("testVerificationToken").asText();

        mvc.perform(
            post("/api/v1/account/verify-email")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new TokenPayload(verification)))
        ).andExpect(status().isOk());

        MvcResult login = mvc.perform(
            post("/api/v1/account/login")
                .cookie(csrfCookie())
                .header(AccountCsrfFilter.HEADER_NAME, csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new Credentials(email, password)))
        ).andExpect(status().isOk()).andReturn();

        return new Session(cookieValue(login, "29harf_session"));
    }

    private String cookieValue(MvcResult result, String name) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).isNotBlank();
        String prefix = name + "=";
        int start = setCookie.indexOf(prefix);
        assertThat(start).isGreaterThanOrEqualTo(0);
        start += prefix.length();
        int end = setCookie.indexOf(';', start);
        return end < 0 ? setCookie.substring(start) : setCookie.substring(start, end);
    }

    private Cookie sessionCookie(Session session) {
        return new Cookie("29harf_session", session.token());
    }

    private Cookie csrfCookie() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, csrfToken());
    }

    private String csrfToken() {
        return "n13-fixed-csrf-token-for-order-domain";
    }

    private void seedProduct(String skuCode, String price, String stock) {
        Long brand = jdbc.queryForObject("""
            insert into catalog_brands(slug, name, erp_external_id)
            values ('order-brand', 'Order Brand', 'ERP-ORDER-BRAND')
            returning id
            """, Long.class);
        Long category = jdbc.queryForObject("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values ('order-category', 'Order Category', 1, true)
            returning id
            """, Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision
            )
            values (
                'ERP-ORDER-P-1', 'order-product', ?, 'Order Product',
                'Order domain integration test', true, 'PUBLISHED',
                now() - interval '1 minute', 1
            )
            returning id
            """, Long.class, brand);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            """, product, category);
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (?, 'ERP-ORDER-SKU-1', ?, 'default', '8690000013001',
                    'AD', 'TRY', 20.00, ?, ?, true, 1)
            """, product, skuCode, new BigDecimal(price), new BigDecimal(stock));
    }

    private record Credentials(String email, String password) {}
    private record TokenPayload(String token) {}
    private record CartItem(String skuCode, int quantity) {}
    private record AddressSelection(long shippingAddressId, long billingAddressId) {}
    private record DeliverySelection(String shippingMethod, String couponCode) {}
    private record TermsAcceptance(String termsVersion, boolean accepted) {}
    private record AddressPayload(
        String label,
        String recipientName,
        String phone,
        String addressLine1,
        String addressLine2,
        String district,
        String city,
        String postalCode,
        boolean defaultShipping,
        boolean defaultBilling
    ) {}
    private record Session(String token) {}
    private record ReadyCustomer(long accountId, long addressId, Session session) {}
}
