package com.harf29.commerce.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.approval.ApprovalService;
import com.harf29.commerce.payment.FakePaymentGateway.RefundBehavior;
import com.harf29.commerce.payment.PaymentGateway.RefundOutcome;
import com.harf29.commerce.returns.ReturnService;
import com.harf29.commerce.staff.StaffAdminService;
import com.harf29.commerce.staff.StaffPrincipal;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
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
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Refund allocation, caps, idempotency, gateway outcomes, approvals and staff-action approvals. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RefundIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String SECRET = "test-only-fake-webhook-secret-0123456789abcdef";
    static final String PASSWORD = "RefundStaffStrongPass-123";
    static final String CSRF = "refund-csrf-token-integration";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("payment.provider", () -> "fake");
        registry.add("payment.fake.webhook-secret", () -> SECRET);
        registry.add("payment.refund.worker-enabled", () -> "false");
        registry.add("account.preview-mode", () -> "true");
        registry.add("account.session-cookie-name", () -> "29harf_customer_refund");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("notification.worker-enabled", () -> "false");
        registry.add("approval.refund-threshold", () -> "1000.00");
        registry.add("approval.staff-actions-enabled", () -> "true");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PaymentGateway gateway;
    @Autowired RefundService refunds;
    @Autowired RefundExecutionService execution;
    @Autowired ApprovalService approvals;
    @Autowired ReturnService returnService;
    @Autowired StaffAdminService staffAdmin;
    @Autowired com.harf29.commerce.system.SystemHealthService health;

    long accountId, cartId, skuA, skuB;
    StaffPrincipal adminA, adminB, manager, support, content;

    record L(long skuId, String code, String qty, String original, String discount) {}

    @BeforeEach
    void seed() {
        fake().resetRefunds();
        for (String t : List.of("approval_requests", "payment_refund_lines", "payment_refunds", "staff_audit_events",
            "staff_sessions", "return_request_events", "return_request_lines", "return_requests",
            "payment_provider_events", "payment_reconciliation_jobs", "payment_attempts", "inventory_reservations",
            "commerce_order_events", "commerce_shipments", "commerce_order_lines", "commerce_orders", "checkout_drafts",
            "commerce_cart_items", "commerce_carts", "notification_outbox", "customer_access_events", "customer_favorites",
            "customer_addresses", "customer_account_tokens", "customer_sessions", "customer_auth_rate_limits",
            "customer_accounts", "staff_account_roles", "staff_accounts", "search_index_outbox", "catalog_product_images",
            "catalog_sku_option_values", "catalog_product_attribute_values", "catalog_attribute_options",
            "catalog_attributes", "catalog_skus", "catalog_product_categories", "catalog_products",
            "catalog_categories", "catalog_brands")) {
            jdbc.update("delete from " + t);
        }
        accountId = jdbc.queryForObject("insert into customer_accounts(email,normalized_email,password_hash,email_verified_at,status) values('rf-buyer@example.test','rf-buyer@example.test','x',now(),'ACTIVE') returning id", Long.class);
        cartId = jdbc.queryForObject("insert into commerce_carts(customer_account_id,status) values(?,'OPEN') returning id", Long.class, accountId);
        Long brand = jdbc.queryForObject("insert into catalog_brands(slug,name,erp_external_id) values('rf-brand','Rf Brand','ERP-RF-B') returning id", Long.class);
        Long product = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id,slug,brand_id,name,description,is_active,publication_status,published_at,source_revision)
            values('ERP-RF-P','rf-product',?, 'Rf Product','x',true,'PUBLISHED',now()-interval '1 day',1) returning id
            """, Long.class, brand);
        skuA = sku(product, "RF-A", "8690000000111", "a");
        skuB = sku(product, "RF-B", "8690000000122", "b");
        adminA = staff("admin-a@example.test", "ADMIN");
        adminB = staff("admin-b@example.test", "ADMIN");
        manager = staff("manager@example.test", "MANAGEMENT");
        support = staff("support@example.test", "SUPPORT");
        content = staff("content@example.test", "CONTENT");
    }

    // ---------------------------------------------------------------- allocation math

    @Test
    void allocatorSplitsPaidLineAmountProRataAndLastUnitTakesTheRemainder() {
        BigDecimal gross = new BigDecimal("100.00");
        BigDecimal three = new BigDecimal("3");
        BigDecimal first = RefundAllocator.lineAmount(gross, three, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE);
        BigDecimal second = RefundAllocator.lineAmount(gross, three, BigDecimal.ONE, first, BigDecimal.ONE);
        BigDecimal third = RefundAllocator.lineAmount(gross, three, new BigDecimal("2"), first.add(second), BigDecimal.ONE);
        assertThat(first).isEqualByComparingTo("33.33");
        assertThat(second).isEqualByComparingTo("33.33");
        assertThat(third).isEqualByComparingTo("33.34");
        assertThat(first.add(second).add(third)).isEqualByComparingTo(gross);
        assertThatThrownBy(() -> RefundAllocator.lineAmount(gross, three, new BigDecimal("2"), first.add(second), new BigDecimal("2")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void disabledGatewayRefusesRefundsClearly() {
        var disabled = new DisabledPaymentGateway();
        assertThatThrownBy(() -> disabled.refund("ref", BigDecimal.TEN, "TRY", "key"))
            .isInstanceOfSatisfying(PaymentException.class, e -> assertThat(e.status().value()).isEqualTo(409));
        assertThatThrownBy(() -> disabled.queryRefund("key")).isInstanceOf(PaymentException.class);
    }

    @Test
    void refundUsesDiscountedLineAmountAndShippingFlag() {
        // A: 2 x 50 = 100 - 10 coupon share = 90 paid; B: 1 x 50 - 5 = 45 paid; shipping 30; captured 165.
        String order = order("o-alloc", "30.00", new L(skuA, "RF-A", "2", "100.00", "10.00"), new L(skuB, "RF-B", "1", "50.00", "5.00"));
        String ret = receivedReturn(order, Map.of(1, "1", 2, "1"));

        var ctx = refunds.returnContext(support, ret, true);
        assertThat(ctx.capturedAmount()).isEqualByComparingTo("165.00");
        assertThat(ctx.lines()).extracting(RefundService.BreakdownLine::refundableAmount)
            .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
            .containsExactly(new BigDecimal("45.00"), new BigDecimal("45.00"));
        assertThat(ctx.merchandiseTotal()).isEqualByComparingTo("90.00");
        assertThat(ctx.shippingTotal()).isEqualByComparingTo("30.00");
        assertThat(ctx.total()).isEqualByComparingTo("120.00");
        assertThat(ctx.requiresApproval()).isFalse();

        var withoutShipping = refunds.returnContext(support, ret, false);
        assertThat(withoutShipping.total()).isEqualByComparingTo("90.00");

        var view = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), true, null, null));
        assertThat(view.status()).isEqualTo("SUCCEEDED");
        assertThat(view.amount()).isEqualByComparingTo("120.00");
        assertThat(view.shippingAmount()).isEqualByComparingTo("30.00");
        assertThat(fake().refundedTotalFor(captureRef(order))).isEqualByComparingTo("120.00");
        assertThat(returnService.get(ret).refundStatus()).isEqualTo("REFUNDED");
        // Shipping can only be refunded once.
        assertConflict(() -> refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), true, null, null)));
    }

    @Test
    void multiplePartialRefundsNeverExceedLineOrCapturedAmount() {
        String order = order("o-partial", "0.00", new L(skuA, "RF-A", "3", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "3"));
        BigDecimal total = BigDecimal.ZERO;
        for (int i = 0; i < 3; i++) {
            var view = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(
                key(), false, null, List.of(new RefundService.LineInput(1, BigDecimal.ONE))));
            assertThat(view.status()).isEqualTo("SUCCEEDED");
            total = total.add(view.amount());
        }
        assertThat(total).isEqualByComparingTo("100.00");
        assertConflict(() -> refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(
            key(), false, null, List.of(new RefundService.LineInput(1, BigDecimal.ONE)))));
        assertThat(refunds.orderRefunds(support, order).remainingCap()).isEqualByComparingTo("0.00");
        assertThat(activeRefundTotal(order)).isLessThanOrEqualTo(capturedOf(order));
    }

    // ---------------------------------------------------------------- idempotency + concurrency

    @Test
    void replayWithSameKeyDoesNotRefundTwiceAndDifferentContentConflicts() {
        String order = order("o-replay", "0.00", new L(skuA, "RF-A", "2", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "2"));
        String key = key();
        var first = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key, false, null, null));
        var again = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key, false, null, null));
        assertThat(again.refundKey()).isEqualTo(first.refundKey());
        assertThat(count("payment_refunds")).isEqualTo(1);
        assertThat(fake().refundCalls()).isEqualTo(1);
        assertThat(fake().refundedTotalFor(captureRef(order))).isEqualByComparingTo("100.00");
        assertConflict(() -> refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(
            key, true, "başka", List.of(new RefundService.LineInput(1, BigDecimal.ONE)))));
        assertThatThrownBy(() -> refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput("x", false, null, null)))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
    }

    @Test
    void concurrentRefundRequestsCannotExceedTheCapturedAmount() throws Exception {
        String order = order("o-race", "0.00", new L(skuA, "RF-A", "1", "200.00", "0.00"));
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit((Callable<Boolean>) () -> {
                start.await();
                try {
                    refunds.requestGoodwill(support, order, new RefundService.GoodwillInput(
                        key(), new BigDecimal("50.00"), "SERVICE_RECOVERY", "gecikme için telafi"));
                    return true;
                } catch (ResponseStatusException conflict) {
                    return false;
                }
            }));
        }
        start.countDown();
        int accepted = 0;
        for (Future<Boolean> result : results) if (result.get()) accepted++;
        pool.shutdown();
        assertThat(accepted).isEqualTo(4);
        assertThat(activeRefundTotal(order)).isEqualByComparingTo("200.00");
        assertThat(activeRefundTotal(order)).isLessThanOrEqualTo(capturedOf(order));
    }

    @Test
    void capEqualsCapturedAmountAcrossGoodwillAndReturnRefunds() {
        String order = order("o-cap", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        refunds.requestGoodwill(support, order, new RefundService.GoodwillInput(key(), new BigDecimal("60.00"), "OTHER", "telafi"));
        // Only 40.00 is left for the 100.00 line.
        assertConflict(() -> refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null)));
        assertConflict(() -> refunds.requestGoodwill(support, order, new RefundService.GoodwillInput(key(), new BigDecimal("40.01"), "OTHER", "fazla")));
        assertThat(refunds.orderRefunds(support, order).remainingCap()).isEqualByComparingTo("40.00");
    }

    // ---------------------------------------------------------------- gateway outcomes

    @Test
    void failedRefundFreesTheCapAndIsVisibleToStaffButNeutralToCustomers() {
        String order = order("o-fail", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        fake().setRefundBehavior(RefundBehavior.FAIL);
        var failed = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.failureCode()).isEqualTo("DEMO_DECLINED");
        assertThat(returnService.get(ret).refundStatus()).isEqualTo("PROCESSING");
        fake().setRefundBehavior(RefundBehavior.SUCCEED);
        var ok = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        assertThat(ok.status()).isEqualTo("SUCCEEDED");
        assertThat(returnService.get(ret).refundStatus()).isEqualTo("REFUNDED");
        var events = returnService.get(ret).events();
        assertThat(events).extracting(ReturnService.Event::message)
            .contains("İade ödemeniz işleme alındı.", "İade ödemeniz tamamlandı.");
        assertThat(events.toString()).doesNotContain("fake").doesNotContain("DEMO_DECLINED");
    }

    @Test
    void pendingRefundIsSettledBySignedWebhookAndReplayIsDeduplicated() throws Exception {
        String order = order("o-hook", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        fake().setRefundBehavior(RefundBehavior.PENDING);
        var pending = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        assertThat(pending.status()).isEqualTo("SUBMITTED");
        assertThat(returnService.get(ret).refundStatus()).isEqualTo("PROCESSING");

        var bad = fake().refundNotification(pending.refundKey(), order, RefundOutcome.SUCCEEDED);
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(bad.body())
            .header(FakePaymentGateway.SIGNATURE_HEADER, "t=1,v1=" + "0".repeat(64))).andExpect(status().isUnauthorized());
        assertThat(refundStatus(pending.refundKey())).isEqualTo("SUBMITTED");

        var signed = fake().refundNotification(pending.refundKey(), order, RefundOutcome.SUCCEEDED);
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(signed.body())
            .header(FakePaymentGateway.SIGNATURE_HEADER, signed.headers().get(FakePaymentGateway.SIGNATURE_HEADER)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(false));
        assertThat(refundStatus(pending.refundKey())).isEqualTo("SUCCEEDED");
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(signed.body())
            .header(FakePaymentGateway.SIGNATURE_HEADER, signed.headers().get(FakePaymentGateway.SIGNATURE_HEADER)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));
        assertThat(jdbc.queryForObject("select count(*) from payment_provider_events where event_kind='REFUND'", Integer.class)).isEqualTo(1);
        assertThat(returnService.get(ret).refundStatus()).isEqualTo("REFUNDED");
        // Refund events never leak into the payment event list.
        assertThat(jdbc.queryForObject("select count(*) from payment_provider_events where event_kind='PAYMENT'", Integer.class)).isZero();
    }

    @Test
    void webhookWithWrongAmountOrConflictingStateRaisesAttentionInsteadOfChangingMoneyState() throws Exception {
        String order = order("o-mismatch", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        fake().setRefundBehavior(RefundBehavior.PENDING);
        var pending = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        var wrong = fake().refundNotification(pending.refundKey(), order, RefundOutcome.PENDING, new BigDecimal("1.00"), "evt-wrong-amount");
        // Provider says SUCCEEDED but for another amount: build by hand through the same signer.
        var body = new String(wrong.body(), java.nio.charset.StandardCharsets.UTF_8).replace("\"PENDING\"", "\"SUCCEEDED\"");
        byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(bytes)
            .header(FakePaymentGateway.SIGNATURE_HEADER, fake().sign(bytes, System.currentTimeMillis() / 1000)))
            .andExpect(status().isOk());
        var row = jdbc.queryForMap("select status, needs_attention, attention_reason from payment_refunds");
        assertThat(row.get("status")).isEqualTo("SUBMITTED");
        assertThat(row.get("needs_attention")).isEqualTo(true);
        assertThat(row.get("attention_reason")).isEqualTo("AMOUNT_OR_CURRENCY_MISMATCH");
        // Still counts against the cap while it needs attention.
        assertThat(refunds.orderRefunds(support, order).remainingCap()).isEqualByComparingTo("0.00");

        // Conflicting later event for a succeeded refund.
        String order2 = order("o-conflict", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret2 = receivedReturn(order2, Map.of(1, "1"));
        fake().setRefundBehavior(RefundBehavior.SUCCEED);
        var done = refunds.requestForReturn(support, ret2, new RefundService.ReturnRefundInput(key(), false, null, null));
        var failedLater = fake().refundNotification(done.refundKey(), order2, RefundOutcome.FAILED, null, "evt-conflict");
        mvc.perform(post("/api/v1/payments/webhooks/fake").contentType(MediaType.APPLICATION_JSON).content(failedLater.body())
            .header(FakePaymentGateway.SIGNATURE_HEADER, failedLater.headers().get(FakePaymentGateway.SIGNATURE_HEADER)))
            .andExpect(status().isOk());
        assertThat(refundStatus(done.refundKey())).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("select needs_attention from payment_refunds where refund_key=?", Boolean.class, done.refundKey())).isTrue();
    }

    @Test
    void timeoutAfterAcceptIsRecoveredByQueryWithoutResending() {
        String order = order("o-timeout", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        fake().setRefundBehavior(RefundBehavior.TIMEOUT_AFTER_ACCEPT);
        var view = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        assertThat(view.status()).isEqualTo("SUBMITTED");
        assertThat(view.attempts()).isEqualTo(1);
        assertThat(fake().refundCalls()).isEqualTo(1);

        fake().setRefundBehavior(RefundBehavior.SUCCEED);
        makeDue();
        assertThat(execution.runDue()).isEqualTo(1);
        assertThat(refundStatus(view.refundKey())).isEqualTo("SUCCEEDED");
        assertThat(fake().refundCalls()).isEqualTo(1); // recovered by query, not by a second submission
        assertThat(fake().refundCount()).isEqualTo(1);
    }

    @Test
    void timeoutWhereRequestWasLostIsResentSafelyUnderTheSameKey() {
        String order = order("o-lost", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        fake().setRefundBehavior(RefundBehavior.TIMEOUT_LOST);
        var view = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        assertThat(view.status()).isEqualTo("SUBMITTED");
        assertThat(fake().refundCount()).isZero();

        fake().setRefundBehavior(RefundBehavior.SUCCEED);
        makeDue();
        execution.runDue();
        assertThat(refundStatus(view.refundKey())).isEqualTo("SUCCEEDED");
        assertThat(fake().refundCount()).isEqualTo(1);
        assertThat(fake().refundedTotalFor(captureRef(order))).isEqualByComparingTo("100.00");
        // A further run does nothing.
        makeDue();
        assertThat(execution.runDue()).isZero();
    }

    @Test
    void exhaustedRetriesMarkTheRefundForManualAttentionAndRetryReopensIt() {
        String order = order("o-exhaust", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        fake().setRefundBehavior(RefundBehavior.TIMEOUT_LOST);
        var view = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        jdbc.update("update payment_refunds set attempts = 11, next_attempt_at = now() - interval '1 second'");
        execution.runDue();
        var row = jdbc.queryForMap("select needs_attention, attention_reason, status from payment_refunds");
        assertThat(row.get("needs_attention")).isEqualTo(true);
        assertThat((String) row.get("attention_reason")).startsWith("MAX_ATTEMPTS");
        assertThat(row.get("status")).isEqualTo("SUBMITTED");
        // Not picked up automatically any more.
        makeDue();
        assertThat(execution.runDue()).isZero();
        assertThatThrownBy(() -> refunds.retry(support, view.refundKey()))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(403));
        fake().setRefundBehavior(RefundBehavior.SUCCEED);
        var retried = refunds.retry(manager, view.refundKey());
        assertThat(retried.status()).isEqualTo("SUCCEEDED");
        assertThat(retried.needsAttention()).isFalse();
    }

    @Test
    void refundsNeverChangeStockAndNeedAnApprovedOrReceivedReturn() {
        String order = order("o-stock", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        BigDecimal stockBefore = jdbc.queryForObject("select stock_quantity from catalog_skus where id=?", BigDecimal.class, skuA);
        String returnKey = returnService.create(accountId, order, new ReturnService.CreateInput(UUID.randomUUID().toString(), "DAMAGED", "x",
            List.of(new ReturnService.LineInput(1, BigDecimal.ONE)))).returnKey();
        // SUBMITTED return: no refund yet.
        assertConflict(() -> refunds.requestForReturn(support, returnKey, new RefundService.ReturnRefundInput(key(), false, null, null)));
        returnService.transition(returnKey, new ReturnService.Transition(0, "APPROVED", ""), support.staffId());
        var view = refunds.requestForReturn(support, returnKey, new RefundService.ReturnRefundInput(key(), false, null, null));
        assertThat(view.status()).isEqualTo("SUCCEEDED");
        returnService.transition(returnKey, new ReturnService.Transition(1, "RECEIVED", ""), support.staffId());
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where id=?", BigDecimal.class, skuA))
            .isEqualByComparingTo(stockBefore);
    }

    // ---------------------------------------------------------------- approvals

    @Test
    void refundAboveThresholdWaitsForAnotherApproverAndSelfApprovalIsForbidden() {
        String order = order("o-big", "0.00", new L(skuA, "RF-A", "1", "1500.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        var ctx = refunds.returnContext(support, ret, false);
        assertThat(ctx.requiresApproval()).isTrue();
        var pending = refunds.requestForReturn(adminA, ret, new RefundService.ReturnRefundInput(key(), false, null, null));
        assertThat(pending.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(fake().refundCalls()).isZero();
        var approval = approvals.get(pending.approvalKey());
        assertThat(approval.status()).isEqualTo("PENDING");
        assertThat(approval.type()).isEqualTo("REFUND");
        assertThat(approval.amount()).isEqualByComparingTo("1500.00");
        assertThat(approval.payload().toString()).doesNotContain("@");

        assertForbidden(() -> approvals.approve(approval.approvalKey(), approval.version(), adminA, ""));   // self
        assertForbidden(() -> approvals.approve(approval.approvalKey(), approval.version(), support, ""));  // role
        assertForbidden(() -> approvals.approve(approval.approvalKey(), approval.version(), content, ""));
        assertThat(refundStatus(pending.refundKey())).isEqualTo("PENDING_APPROVAL");

        var decision = approvals.approve(approval.approvalKey(), approval.version(), manager, "uygun");
        assertThat(decision.approval().status()).isEqualTo("APPROVED");
        assertThat(refundStatus(pending.refundKey())).isEqualTo("SUCCEEDED");
        assertThat(fake().refundCalls()).isEqualTo(1);
        // Deciding twice is a conflict and does not refund again.
        assertConflict(() -> approvals.approve(approval.approvalKey(), approval.version() + 1, adminB, ""));
        assertThat(fake().refundCalls()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select approved_by_staff_id from payment_refunds", Long.class)).isEqualTo(manager.staffId());
    }

    @Test
    void rejectionRequiresANoteAndFailsTheRefundWhileExpiryNeverExecutes() {
        String order = order("o-goodwill", "0.00", new L(skuA, "RF-A", "1", "300.00", "0.00"));
        var goodwill = refunds.requestGoodwill(support, order, new RefundService.GoodwillInput(
            key(), new BigDecimal("25.00"), "DELAYED_DELIVERY", "teslimat gecikmesi"));
        assertThat(goodwill.status()).isEqualTo("PENDING_APPROVAL"); // goodwill always needs approval
        var approval = approvals.get(goodwill.approvalKey());
        assertThat(approval.payload()).containsEntry("reasonCode", "DELAYED_DELIVERY").doesNotContainKey("reason");

        assertThatThrownBy(() -> approvals.reject(approval.approvalKey(), approval.version(), adminA, " "))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
        var rejected = approvals.reject(approval.approvalKey(), approval.version(), adminA, "Gerekçe yetersiz");
        assertThat(rejected.approval().status()).isEqualTo("REJECTED");
        var row = jdbc.queryForMap("select status, failure_code from payment_refunds");
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("failure_code")).isEqualTo("APPROVAL_REJECTED");
        assertThat(fake().refundCalls()).isZero();
        assertThat(refunds.orderRefunds(support, order).remainingCap()).isEqualByComparingTo("300.00");

        // Expiry
        var second = refunds.requestGoodwill(support, order, new RefundService.GoodwillInput(
            key(), new BigDecimal("30.00"), "OTHER", "ikinci telafi"));
        jdbc.update("update approval_requests set expires_at = now() - interval '1 minute' where approval_key = ?", second.approvalKey());
        var current = approvals.get(second.approvalKey());
        assertConflict(() -> approvals.approve(current.approvalKey(), current.version(), adminB, ""));
        assertThat(approvals.get(second.approvalKey()).status()).isEqualTo("EXPIRED");
        assertThat(refundStatus(second.refundKey())).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select failure_code from payment_refunds where refund_key=?", String.class, second.refundKey()))
            .isEqualTo("APPROVAL_EXPIRED");
        assertThat(fake().refundCalls()).isZero();

        // The scheduled sweep expires the rest.
        var third = refunds.requestGoodwill(support, order, new RefundService.GoodwillInput(
            key(), new BigDecimal("10.00"), "OTHER", "üçüncü"));
        jdbc.update("update approval_requests set expires_at = now() - interval '1 minute' where approval_key = ?", third.approvalKey());
        assertThat(approvals.expireDue()).isEqualTo(1);
        assertThat(approvals.get(third.approvalKey()).status()).isEqualTo("EXPIRED");
    }

    @Test
    void approvalsAndRefundsAreAuditedWithoutPersonalData() {
        String order = order("o-audit", "0.00", new L(skuA, "RF-A", "1", "1200.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        var pending = refunds.requestForReturn(support, ret, new RefundService.ReturnRefundInput(key(), false, "iç not", null));
        var approval = approvals.get(pending.approvalKey());
        approvals.approve(approval.approvalKey(), approval.version(), adminA, "tamam");
        List<String> actions = jdbc.queryForList("select action from staff_audit_events order by id", String.class);
        assertThat(actions).contains("REFUND_REQUEST", "APPROVAL_REQUEST", "APPROVAL_APPROVE", "REFUND_SUCCEEDED");
        for (String metadata : jdbc.queryForList("select metadata::text from staff_audit_events", String.class)) {
            assertThat(metadata).doesNotContain("@").doesNotContain("tamam").doesNotContain("iç not");
        }
    }

    // ---------------------------------------------------------------- HTTP roles

    @Test
    void httpEndpointsEnforceRoles() throws Exception {
        String order = order("o-http", "0.00", new L(skuA, "RF-A", "1", "100.00", "0.00"));
        String ret = receivedReturn(order, Map.of(1, "1"));
        Cookie supportCookie = login("support@example.test");
        Cookie contentCookie = login("content@example.test");
        Cookie adminCookie = login("admin-a@example.test");

        mvc.perform(get("/api/v1/admin/returns/" + ret + "/refund").cookie(contentCookie)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/returns/" + ret + "/refund").cookie(supportCookie))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(100.00));
        mvc.perform(post("/api/v1/admin/returns/" + ret + "/refund").cookie(contentCookie, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"idempotencyKey\":\"" + key() + "\"}")).andExpect(status().isForbidden());
        MvcResult created = mvc.perform(post("/api/v1/admin/returns/" + ret + "/refund").cookie(supportCookie, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{\"idempotencyKey\":\"" + key() + "\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED")).andReturn();
        assertThat(json.readTree(created.getResponse().getContentAsString()).path("refundKey").asString()).startsWith("rf_");

        mvc.perform(get("/api/v1/admin/approvals").cookie(supportCookie)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/approvals").cookie(adminCookie)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/work-queue").cookie(adminCookie)).andExpect(status().isOk())
            .andExpect(jsonPath("$.groups[?(@.key=='approvals')]").exists());
        mvc.perform(post("/api/v1/admin/orders/" + order + "/goodwill-refund").cookie(contentCookie, csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- staff actions

    @Test
    void staffPasswordResetAndAdminEscalationWaitForApprovalWhenEnabled() {
        long target = support.staffId();
        String hashBefore = jdbc.queryForObject("select password_hash from staff_accounts where id=?", String.class, target);

        var pending = staffAdmin.resetPassword(adminA.staffId(), target);
        assertThat(pending.temporaryPassword()).isNull();
        assertThat(pending.staff().pendingApprovalKey()).startsWith("apr_");
        assertThat(jdbc.queryForObject("select password_hash from staff_accounts where id=?", String.class, target)).isEqualTo(hashBefore);
        // A second request for the same subject reuses the open one.
        assertThat(staffAdmin.resetPassword(adminA.staffId(), target).staff().pendingApprovalKey())
            .isEqualTo(pending.staff().pendingApprovalKey());
        var approval = approvals.get(pending.staff().pendingApprovalKey());
        assertForbidden(() -> approvals.approve(approval.approvalKey(), approval.version(), adminA, ""));
        var decision = approvals.approve(approval.approvalKey(), approval.version(), adminB, "");
        String temporary = (String) decision.result().get("temporaryPassword");
        assertThat(temporary).hasSize(20);
        assertThat(passwordEncoder.matches(temporary, jdbc.queryForObject("select password_hash from staff_accounts where id=?", String.class, target))).isTrue();
        for (String metadata : jdbc.queryForList("select metadata::text from staff_audit_events", String.class)) {
            assertThat(metadata).doesNotContain(temporary);
        }

        // Escalation of CONTENT -> ADMIN.
        long contentId = content.staffId();
        long version = jdbc.queryForObject("select version from staff_accounts where id=?", Long.class, contentId);
        var update = staffAdmin.update(adminA.staffId(), contentId,
            new StaffAdminService.UpdateInput(null, List.of("ADMIN"), version));
        assertThat(update.pendingApprovalKey()).isNotNull();
        assertThat(update.roles()).containsExactly("CONTENT");
        var escalation = approvals.get(update.pendingApprovalKey());
        approvals.approve(escalation.approvalKey(), escalation.version(), manager, "");
        assertThat(jdbc.queryForList("select role from staff_account_roles where staff_account_id=?", String.class, contentId))
            .containsExactly("ADMIN");

        // Non-escalating role changes are not gated.
        long supportVersion = jdbc.queryForObject("select version from staff_accounts where id=?", Long.class, target);
        var plain = staffAdmin.update(adminA.staffId(), target,
            new StaffAdminService.UpdateInput(null, List.of("SUPPORT", "WAREHOUSE"), supportVersion));
        assertThat(plain.pendingApprovalKey()).isNull();
        assertThat(plain.roles()).containsExactlyInAnyOrder("SUPPORT", "WAREHOUSE");
    }

    @Test
    void managementCannotApproveTheResetOfAnAdminAccountBecauseItWouldHandThemItsPassword() {
        String hashBefore = jdbc.queryForObject("select password_hash from staff_accounts where id=?", String.class, adminB.staffId());
        var pending = staffAdmin.resetPassword(adminA.staffId(), adminB.staffId());
        var approval = approvals.get(pending.staff().pendingApprovalKey());

        assertForbidden(() -> approvals.approve(approval.approvalKey(), approval.version(), manager, ""));
        // Rolled back: still pending, password untouched, nothing for the manager to sign in with.
        assertThat(approvals.get(approval.approvalKey()).status()).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select password_hash from staff_accounts where id=?", String.class, adminB.staffId()))
            .isEqualTo(hashBefore);

        // Another ADMIN can still approve it, and a manager may approve resets of non-admin accounts.
        var decision = approvals.approve(approval.approvalKey(), approval.version(), staff("admin-d@example.test", "ADMIN"), "");
        assertThat((String) decision.result().get("temporaryPassword")).hasSize(20);
        var supportReset = staffAdmin.resetPassword(adminA.staffId(), support.staffId());
        var supportApproval = approvals.get(supportReset.staff().pendingApprovalKey());
        assertThat((String) approvals.approve(supportApproval.approvalKey(), supportApproval.version(), manager, "")
            .result().get("temporaryPassword")).hasSize(20);
    }

    @Test
    void staleEscalationRequestRollsBackAndStaysPending() {
        long contentId = content.staffId();
        long version = jdbc.queryForObject("select version from staff_accounts where id=?", Long.class, contentId);
        var update = staffAdmin.update(adminA.staffId(), contentId,
            new StaffAdminService.UpdateInput(null, List.of("ADMIN"), version));
        jdbc.update("update staff_accounts set version = version + 1 where id=?", contentId);
        var approval = approvals.get(update.pendingApprovalKey());
        assertConflict(() -> approvals.approve(approval.approvalKey(), approval.version(), adminB, ""));
        assertThat(approvals.get(approval.approvalKey()).status()).isEqualTo("PENDING");
        assertThat(jdbc.queryForList("select role from staff_account_roles where staff_account_id=?", String.class, contentId))
            .containsExactly("CONTENT");
    }

    @Test
    void systemHealthFlagsStaleApprovalsAndRefundsNeedingAttention() {
        String order = order("o-health", "0.00", new L(skuA, "RF-A", "1", "300.00", "0.00"));
        var goodwill = refunds.requestGoodwill(support, order, new RefundService.GoodwillInput(
            key(), new BigDecimal("10.00"), "OTHER", "sağlık"));
        var report = health.report();
        assertThat(report.checks()).extracting(com.harf29.commerce.system.SystemHealthService.Check::key)
            .contains("refunds", "approvals");
        assertThat(check(report, "approvals").status()).isEqualTo(com.harf29.commerce.system.SystemHealthService.Level.ok);
        jdbc.update("update approval_requests set requested_at = now() - interval '30 hours' where approval_key = ?", goodwill.approvalKey());
        assertThat(check(health.report(), "approvals").status()).isEqualTo(com.harf29.commerce.system.SystemHealthService.Level.warning);
        jdbc.update("update payment_refunds set needs_attention = true, attention_reason = 'TEST'");
        assertThat(check(health.report(), "refunds").status()).isEqualTo(com.harf29.commerce.system.SystemHealthService.Level.critical);
    }

    private static com.harf29.commerce.system.SystemHealthService.Check check(
        com.harf29.commerce.system.SystemHealthService.Report report, String key
    ) {
        return report.checks().stream().filter(c -> c.key().equals(key)).findFirst().orElseThrow();
    }

    // ---------------------------------------------------------------- helpers

    private FakePaymentGateway fake() {
        return (FakePaymentGateway) gateway;
    }

    private static String key() {
        return "req-" + UUID.randomUUID();
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    private String refundStatus(String refundKey) {
        return jdbc.queryForObject("select status from payment_refunds where refund_key=?", String.class, refundKey);
    }

    private void makeDue() {
        jdbc.update("update payment_refunds set next_attempt_at = now() - interval '1 second' where status in ('REQUESTED','SUBMITTED')");
    }

    private BigDecimal capturedOf(String orderKey) {
        return jdbc.queryForObject("""
            select a.amount from payment_attempts a join commerce_orders o on o.id=a.order_id where o.order_key=?
            """, BigDecimal.class, orderKey);
    }

    private BigDecimal activeRefundTotal(String orderKey) {
        return jdbc.queryForObject("""
            select coalesce(sum(r.amount),0) from payment_refunds r join commerce_orders o on o.id=r.order_id
             where o.order_key=? and (r.status<>'FAILED' or r.needs_attention)
            """, BigDecimal.class, orderKey);
    }

    private String captureRef(String orderKey) {
        return jdbc.queryForObject("""
            select a.capture_reference from payment_attempts a join commerce_orders o on o.id=a.order_id where o.order_key=?
            """, String.class, orderKey);
    }

    private static void assertConflict(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
    }

    private static void assertForbidden(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(403));
    }

    private long sku(long product, String code, String barcode, String variant) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,currency,vat_rate,public_price,stock_quantity,is_active,source_revision)
            values(?,?,?,?,?,'AD','TRY',20,100,50,true,1) returning id
            """, Long.class, product, "ERP-" + code, code, variant, barcode);
    }

    /** Paid order with a captured payment attempt; a line's paid amount is original - discount. */
    private String order(String key, String shipping, L... lines) {
        OffsetDateTime now = OffsetDateTime.now();
        BigDecimal original = BigDecimal.ZERO, discount = BigDecimal.ZERO;
        for (L l : lines) {
            original = original.add(new BigDecimal(l.original()));
            discount = discount.add(new BigDecimal(l.discount()));
        }
        BigDecimal ship = new BigDecimal(shipping);
        BigDecimal grand = original.subtract(discount).add(ship);
        Long draft = jdbc.queryForObject("""
            insert into checkout_drafts(account_id,cart_id,shipping_method,terms_version,terms_accepted_at,quote_fingerprint,quoted_grand_total,step,expires_at,closed_at)
            values(?,?,'STANDARD','t1',?,repeat('d',64),100,'PAYMENT',?,?) returning id
            """, Long.class, accountId, cartId, now, now.plusMinutes(15), now);
        Long id = jdbc.queryForObject("""
            insert into commerce_orders(order_key,account_id,checkout_draft_id,idempotency_key,status,fulfilment_status,currency,merchandise_gross,discount,shipping_gross,
              net_total,vat_total,grand_total,shipping_method,shipping_address_snapshot,billing_address_snapshot,terms_version,terms_accepted_at,quote_fingerprint,
              reservation_expires_at,paid_at,created_at,updated_at)
            values(?,?,?,?,'PAID','UNFULFILLED','TRY',?,?,?,?,0,?,'STANDARD','{}'::jsonb,'{}'::jsonb,'t1',?,repeat('e',64),?,?,?,?) returning id
            """, Long.class, key, accountId, draft, "idem-" + key, original, discount, ship, grand, grand, now, now.plusMinutes(15), now, now, now);
        int n = 1;
        for (L l : lines) {
            BigDecimal gross = new BigDecimal(l.original()).subtract(new BigDecimal(l.discount()));
            BigDecimal qty = new BigDecimal(l.qty());
            jdbc.update("""
                insert into commerce_order_lines(order_id,line_no,sku_id,sku_code,product_slug,product_name,quantity,unit_gross,vat_rate,original_gross,discount,net,vat,gross)
                values(?,?,?,?,'rf-product',?,?,?,20,?,?,?,?,?)
                """, id, n++, l.skuId(), l.code(), "Ürün " + l.code(), qty,
                new BigDecimal(l.original()).divide(qty, 2, java.math.RoundingMode.HALF_UP),
                new BigDecimal(l.original()), new BigDecimal(l.discount()),
                gross.divide(new BigDecimal("1.2"), 2, java.math.RoundingMode.HALF_UP),
                gross.subtract(gross.divide(new BigDecimal("1.2"), 2, java.math.RoundingMode.HALF_UP)), gross);
        }
        String attemptKey = "att-" + key;
        jdbc.update("""
            insert into payment_attempts(attempt_key,order_id,attempt_no,provider,provider_attempt_id,status,amount,currency,capture_reference)
            values(?,?,1,'fake',?,'CAPTURED',?,'TRY',?)
            """, attemptKey, id, "fakesess_" + attemptKey, grand, "fakepay_" + attemptKey);
        return key;
    }

    private String receivedReturn(String orderKey, Map<Integer, String> quantities) {
        List<ReturnService.LineInput> lines = new ArrayList<>();
        quantities.forEach((lineNo, qty) -> lines.add(new ReturnService.LineInput(lineNo, new BigDecimal(qty))));
        String returnKey = returnService.create(accountId, orderKey, new ReturnService.CreateInput(
            UUID.randomUUID().toString(), "DAMAGED", "test", lines)).returnKey();
        returnService.transition(returnKey, new ReturnService.Transition(0, "APPROVED", ""), support.staffId());
        returnService.transition(returnKey, new ReturnService.Transition(1, "RECEIVED", ""), support.staffId());
        return returnKey;
    }

    private StaffPrincipal staff(String email, String role) {
        Long id = jdbc.queryForObject("insert into staff_accounts(email,normalized_email,password_hash,status) values(?,?,?,'ACTIVE') returning id",
            Long.class, email, email, passwordEncoder.encode(PASSWORD));
        jdbc.update("insert into staff_account_roles(staff_account_id,role) values(?,?)", id, role);
        return new StaffPrincipal(id, email, new HashSet<>(Set.of(role)));
    }

    private Cookie login(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf()).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))))
            .andExpect(status().isOk()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }

    private Cookie csrf() {
        return new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF);
    }
}
