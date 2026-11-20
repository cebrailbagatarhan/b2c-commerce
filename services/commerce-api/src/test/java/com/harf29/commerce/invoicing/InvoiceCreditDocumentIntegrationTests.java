package com.harf29.commerce.invoicing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.invoicing.FakeInvoiceGateway.Step;
import com.harf29.commerce.payment.RefundService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

/**
 * Return (iade faturası) and cancellation (iptal belgesi) documents: created from the refund's own
 * snapshot, one per refund / order, issued through the same durable worker and demo provider as sales invoices.
 */
class InvoiceCreditDocumentIntegrationTests extends InvoiceTestBase {
    @DynamicPropertySource
    static void providerProperties(DynamicPropertyRegistry registry) {
        registry.add("invoicing.provider", () -> "fake");
    }

    @Autowired InvoiceCreditService credits;
    @Autowired com.harf29.commerce.system.SystemHealthService health;

    // ---- creation from the refund's own snapshot ------------------------

    @Test
    void returnDocumentIsBuiltFromTheRefundSnapshotAndIssuedOnce() throws Exception {
        Fixture f = invoiced("credit-basic@example.test", 3);
        assertThat(f.amount()).isEqualByComparingTo("379.90"); // 3 x 100.00 + 79.90 shipping
        var refund = refund(f, "credit-basic@example.test", true, Map.of(1, "2"));
        assertThat(refund.status()).isEqualTo("SUCCEEDED");
        assertThat(refund.amount()).isEqualByComparingTo("279.90");

        Cookie manager = staff("MANAGEMENT");
        JsonNode first = readJson(mvc.perform(postEmpty(issueUrl(refund), manager)).andExpect(status().isOk()).andReturn());
        assertThat(first.path("changed").asBoolean()).isTrue();
        // Live data changing afterwards (price, name, address) must not leak into the document.
        jdbc.update("update catalog_skus set public_price = 999.00 where sku_code = 'PAY-SKU-1'");
        jdbc.update("update catalog_products set name = 'Renamed live product'");

        Map<String, Object> row = creditDoc(refund.refundKey());
        assertThat(row.get("kind")).isEqualTo("RETURN");
        assertThat(row.get("idempotency_key")).isEqualTo("b2c-inv-ret:" + refund.refundKey());
        assertThat(row.get("trigger_source")).isEqualTo("MANUAL");
        assertThat(row.get("original_document_id")).isEqualTo(doc(f.orderKey()).get("id"));
        JsonNode snapshot = json.readTree(row.get("snapshot").toString());
        assertThat(snapshot.path("refundKey").asString()).isEqualTo(refund.refundKey());
        assertThat(snapshot.path("originalDocumentNumber").asString()).isEqualTo(String.valueOf(doc(f.orderKey()).get("document_number")));
        JsonNode line = snapshot.path("lines").get(0);
        assertThat(snapshot.path("lines")).hasSize(1);
        assertThat(line.path("quantity").asString()).isEqualTo("2");
        assertThat(new BigDecimal(line.path("gross").asString())).isEqualByComparingTo("200.00");
        assertThat(new BigDecimal(line.path("net").asString())).isEqualByComparingTo("166.67");
        assertThat(new BigDecimal(line.path("vat").asString())).isEqualByComparingTo("33.33");
        JsonNode shipping = snapshot.path("shipping");
        assertThat(new BigDecimal(shipping.path("gross").asString())).isEqualByComparingTo("79.90");
        assertThat(new BigDecimal(shipping.path("net").asString())).isEqualByComparingTo("66.58");
        assertThat(new BigDecimal(shipping.path("vat").asString())).isEqualByComparingTo("13.32");
        assertThat(new BigDecimal(shipping.path("vatRate").asString())).isEqualByComparingTo("20.00");
        JsonNode totals = snapshot.path("totals");
        assertThat(new BigDecimal(totals.path("gross").asString())).isEqualByComparingTo("279.90");
        assertThat(new BigDecimal(totals.path("net").asString()).add(new BigDecimal(totals.path("vat").asString())))
            .isEqualByComparingTo("279.90");

        assertThat(worker.runOnce()).isEqualTo(1);
        Map<String, Object> issued = creditDoc(refund.refundKey());
        assertThat(issued.get("status")).isEqualTo("ISSUED");
        assertThat((String) issued.get("document_number")).startsWith("DEMO");
        assertThat(issued.get("provider_id")).isEqualTo("fake");
        assertThat(fakeProvider().returnCalls()).isEqualTo(1);
        assertThat(fakeProvider().issueCalls()).isEqualTo(1); // only the sales invoice used issue()
        var payload = fakeProvider().lastPayload();
        assertThat(payload.documentKind()).isEqualTo("RETURN");
        assertThat(payload.idempotencyKey()).isEqualTo("b2c-inv-ret:" + refund.refundKey());
        assertThat(payload.originalDocumentNumber()).isEqualTo(String.valueOf(doc(f.orderKey()).get("document_number")));
        assertThat(payload.grandTotal()).isEqualByComparingTo("279.90");
        assertThat(payload.shippingGross()).isEqualByComparingTo("79.90");
        assertThat(payload.lines()).hasSize(1);
        assertThat(payload.lines().getFirst().productName()).isEqualTo("Pay Product");
        assertThat(payload.lines().getFirst().quantity()).isEqualByComparingTo("2");
        assertThat(payload.lines().getFirst().gross()).isEqualByComparingTo("200.00");
        assertThat(payload.shippingAddress().toString()).contains("Fatura Test Kullanıcı");
        assertThat(count("invoice_document_files")).isEqualTo(4L); // sale + credit, PDF + XML
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED"); // the sales invoice itself is untouched
        assertThat(auditCount("INVOICE_CREDIT_ISSUE_REQUESTED")).isEqualTo(1L);
        assertThat(auditCount("INVOICE_CREDIT_ISSUED")).isEqualTo(1L);
        String audit = jdbc.queryForObject("select metadata::text from staff_audit_events where action = 'INVOICE_CREDIT_ISSUED'", String.class);
        assertThat(audit).contains("RETURN").doesNotContain("Fatura Test");

        // A repeat does nothing and creates nothing.
        JsonNode again = readJson(mvc.perform(postEmpty(issueUrl(refund), manager)).andExpect(status().isOk()).andReturn());
        assertThat(again.path("changed").asBoolean()).isFalse();
        assertThat(again.path("status").asString()).isEqualTo("ISSUED");
        assertThat(worker.runOnce()).isZero();
        assertThat(count("invoice_documents")).isEqualTo(2L);
        assertThat(auditCount("INVOICE_CREDIT_ISSUE_REQUESTED")).isEqualTo(1L);
    }

    @Test
    void splitRefundsOfOneLineCreditExactlyTheInvoicedNetAndVat() throws Exception {
        jdbc.execute("analyze invoice_documents");
        Fixture f = invoiced("credit-split@example.test", 3);
        Cookie admin = staff("ADMIN");
        List<String> refundKeys = new ArrayList<>();
        String returnKey = receivedReturn(f, "credit-split@example.test", Map.of(1, "3"));
        for (int i = 0; i < 3; i++) {
            var view = refunds.requestForReturn(refundStaff(), returnKey, new RefundService.ReturnRefundInput(
                "req-" + UUID.randomUUID(), false, null, List.of(new RefundService.LineInput(1, BigDecimal.ONE))));
            assertThat(view.status()).isEqualTo("SUCCEEDED");
            mvc.perform(postEmpty("/api/v1/admin/credit-documents/refunds/" + view.refundKey() + "/issue", admin))
                .andExpect(status().isOk());
            refundKeys.add(view.refundKey());
        }
        assertThat(worker.runOnce()).isEqualTo(3);
        BigDecimal net = BigDecimal.ZERO, vat = BigDecimal.ZERO, gross = BigDecimal.ZERO;
        for (String key : refundKeys) {
            JsonNode totals = json.readTree(creditDoc(key).get("snapshot").toString()).path("totals");
            net = net.add(new BigDecimal(totals.path("net").asString()));
            vat = vat.add(new BigDecimal(totals.path("vat").asString()));
            gross = gross.add(new BigDecimal(totals.path("gross").asString()));
        }
        // Order line: gross 300.00 = net 250.00 + vat 50.00. No kuruş is lost or invented across the three credits.
        assertThat(gross).isEqualByComparingTo("300.00");
        assertThat(net).isEqualByComparingTo("250.00");
        assertThat(vat).isEqualByComparingTo("50.00");
        assertThat(fakeProvider().returnCalls()).isEqualTo(3);
    }

    @Test
    void creationRulesAreEnforcedWithoutClientInput() throws Exception {
        Fixture f = payOrder("credit-rules@example.test", INDIVIDUAL, 2);
        Cookie admin = staff("ADMIN");
        // Sales invoice not issued yet: a credit document cannot refer to nothing.
        var early = refund(f, "credit-rules@example.test", false, Map.of(1, "1"));
        mvc.perform(postEmpty(issueUrl(early), admin)).andExpect(status().isConflict());
        assertThat(count("invoice_documents")).isZero();

        assertThat(documents.enqueue(orderId(f.orderKey()), "MANUAL", null)).isTrue();
        assertThat(worker.runOnce()).isEqualTo(1);

        // A refund that did not succeed (still in flight) gets no credit document.
        jdbc.update("update payment_refunds set status = 'SUBMITTED' where refund_key = ?", early.refundKey());
        mvc.perform(postEmpty(issueUrl(early), admin)).andExpect(status().isConflict());
        assertThat(count("invoice_documents")).isEqualTo(1L);
        jdbc.update("update payment_refunds set status = 'SUCCEEDED' where refund_key = ?", early.refundKey());

        // A goodwill refund has no line breakdown.
        var goodwill = refunds.requestGoodwill(refundStaff(), f.orderKey(), new RefundService.GoodwillInput(
            "req-" + UUID.randomUUID(), new BigDecimal("10.00"), "SERVICE_RECOVERY", "gecikme için telafi"));
        jdbc.update("update payment_refunds set status = 'SUCCEEDED' where refund_key = ?", goodwill.refundKey());
        mvc.perform(postEmpty(issueUrl(goodwill), admin)).andExpect(status().isConflict());
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/refunds/rf_unknown/issue", admin)).andExpect(status().isNotFound());
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/orders/ord_unknown/cancellation/issue", admin)).andExpect(status().isNotFound());
        assertThat(count("invoice_documents")).isEqualTo(1L);

        mvc.perform(postEmpty(issueUrl(early), admin)).andExpect(status().isOk());
        assertThat(count("invoice_documents")).isEqualTo(2L);
    }

    @Test
    void manualAndAutomaticTriggersRaceToExactlyOneDocumentPerRefund() throws Exception {
        invoiceProperties.setCreditAutoIssue(true);
        Fixture f = invoiced("credit-race@example.test", 2);
        var refund = refund(f, "credit-race@example.test", false, Map.of(1, "1"));
        // The auto flag already queued it when the refund succeeded; race more triggers on a clean slate.
        assertThat(creditDoc(refund.refundKey()).get("trigger_source")).isEqualTo("AUTO");
        jdbc.update("delete from invoice_documents where kind = 'RETURN'");
        long staffId = seedStaff("credit-race-admin@example.test", "InvStaffPass-123", "ADMIN");
        long refundId = jdbc.queryForObject("select id from payment_refunds where refund_key = ?", Long.class, refund.refundKey());
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int n = i;
            futures.add(pool.submit(() -> {
                start.await();
                if (n % 2 == 0) credits.issueReturnManually(staffId, refund.refundKey());
                else credits.enqueueReturnAutoIfEnabled(refundId);
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();
        assertThat(jdbc.queryForObject("select count(*) from invoice_documents where kind = 'RETURN'", Long.class)).isEqualTo(1L);
        assertThat(auditCount("INVOICE_CREDIT_ISSUE_REQUESTED")).isLessThanOrEqualTo(1L);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeProvider().returnCalls()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(2);
    }

    @Test
    void autoIssueIsOffByDefaultAndNeverBlocksTheRefund() throws Exception {
        Fixture f = invoiced("credit-auto@example.test", 2);
        String email = "credit-auto@example.test";
        var off = refund(f, email, false, Map.of(1, "1"));
        assertThat(off.status()).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("select count(*) from invoice_documents where kind = 'RETURN'", Long.class)).isZero();

        invoiceProperties.setCreditAutoIssue(true);
        var on = refund(f, email, false, Map.of(1, "1"));
        assertThat(creditDoc(on.refundKey()).get("trigger_source")).isEqualTo("AUTO");
        assertThat(jdbc.queryForObject("select count(*) from invoice_documents where kind = 'RETURN'", Long.class)).isEqualTo(1L);

        // Sales invoice not issued yet: the refund still succeeds, no credit document is queued.
        Fixture unissued = payOrder("credit-auto-2@example.test", INDIVIDUAL, 2);
        var skipped = refund(unissued, "credit-auto-2@example.test", false, Map.of(1, "1"));
        assertThat(skipped.status()).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("select count(*) from invoice_documents where kind = 'RETURN'", Long.class)).isEqualTo(1L);
    }

    // ---- provider outcomes: timeout, query, rejection --------------------

    @Test
    void timeoutAfterTheProviderStoredTheCreditIsRecoveredByQueryWithoutASecondDocument() throws Exception {
        Fixture f = invoiced("credit-timeout@example.test", 2);
        var refund = refund(f, "credit-timeout@example.test", false, Map.of(1, "1"));
        queue(refund);
        fakeProvider().script(Step.TIMEOUT_STORED);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(creditDoc(refund.refundKey()).get("status")).isEqualTo("ISSUED");
        assertThat(fakeProvider().returnCalls()).isEqualTo(1);
        assertThat(fakeProvider().queryCalls()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(2);
    }

    @Test
    void unknownOutcomeIsQueriedBeforeAnyResend() throws Exception {
        Fixture f = invoiced("credit-unknown@example.test", 2);
        var refund = refund(f, "credit-unknown@example.test", false, Map.of(1, "1"));
        queue(refund);
        fakeProvider().script(Step.TIMEOUT_STORED).failNextQueries(1);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = creditDoc(refund.refundKey());
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("outcome_unknown")).isEqualTo(true);
        assertThat(row.get("error_class")).isEqualTo("TIMEOUT");
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().returnCalls()).isEqualTo(1); // the second run only queried
        assertThat(fakeProvider().documentCount()).isEqualTo(2);
        assertThat(creditDoc(refund.refundKey()).get("status")).isEqualTo("ISSUED");
    }

    @Test
    void timeoutWithNothingStoredIsRetriedAndStillProducesOneDocument() throws Exception {
        Fixture f = invoiced("credit-timeout-2@example.test", 2);
        var refund = refund(f, "credit-timeout-2@example.test", false, Map.of(1, "1"));
        queue(refund);
        fakeProvider().script(Step.TIMEOUT_NOT_STORED);
        assertThat(worker.runOnce()).isZero();
        assertThat(creditDoc(refund.refundKey()).get("status")).isEqualTo("FAILED");
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(2);
        assertThat(fakeProvider().returnCalls()).isEqualTo(2);
    }

    @Test
    void providerRejectionIsNotRetriedAutomaticallyButAnOperatorCanRetry() throws Exception {
        Fixture f = invoiced("credit-reject@example.test", 2);
        var refund = refund(f, "credit-reject@example.test", false, Map.of(1, "1"));
        queue(refund);
        fakeProvider().script(Step.REJECTION);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = creditDoc(refund.refundKey());
        assertThat(row.get("status")).isEqualTo("REJECTED");
        assertThat(row.get("error_code")).isEqualTo("fake_rejected");
        assertThat((String) row.get("last_error")).doesNotContain("@").doesNotContain("Fatura Test");
        makeDue();
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeProvider().returnCalls()).isEqualTo(1);

        String documentKey = (String) row.get("document_key");
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/" + documentKey + "/retry", staff("SUPPORT")))
            .andExpect(status().isForbidden());
        Cookie manager = staff("MANAGEMENT");
        JsonNode retried = readJson(mvc.perform(postEmpty("/api/v1/admin/credit-documents/" + documentKey + "/retry", manager))
            .andExpect(status().isOk()).andReturn());
        assertThat(retried.path("changed").asBoolean()).isTrue();
        assertThat(auditCount("INVOICE_CREDIT_RETRY")).isEqualTo(1L);
        assertThat(creditDoc(refund.refundKey()).get("attempts")).isEqualTo(0);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(creditDoc(refund.refundKey()).get("status")).isEqualTo("ISSUED");
        JsonNode second = readJson(mvc.perform(postEmpty("/api/v1/admin/credit-documents/" + documentKey + "/retry", manager))
            .andExpect(status().isOk()).andReturn());
        assertThat(second.path("changed").asBoolean()).isFalse();
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/icn_unknown/retry", manager)).andExpect(status().isNotFound());
    }

    @Test
    void exhaustedAttemptsBecomeDeadAndStaffRetry() throws Exception {
        Fixture f = invoiced("credit-dead@example.test", 2);
        var refund = refund(f, "credit-dead@example.test", false, Map.of(1, "1"));
        queue(refund);
        fakeProvider().script(Step.TRANSIENT_FAILURE, Step.TRANSIENT_FAILURE, Step.TRANSIENT_FAILURE);
        for (int i = 0; i < 3; i++) {
            makeDue();
            assertThat(worker.runOnce()).isZero();
        }
        assertThat(creditDoc(refund.refundKey()).get("status")).isEqualTo("DEAD");
        makeDue();
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeProvider().returnCalls()).isEqualTo(3);
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/" + creditDoc(refund.refundKey()).get("document_key") + "/retry",
            staff("ADMIN"))).andExpect(status().isOk());
        assertThat(worker.runOnce()).isEqualTo(1);
    }

    // ---- cancellation documents -------------------------------------------

    @Test
    void cancellationVoidsTheSalesInvoiceOnceAndExcludesReturnDocuments() throws Exception {
        Fixture f = invoiced("credit-cancel@example.test", 2);
        Cookie manager = staff("MANAGEMENT");
        String url = "/api/v1/admin/credit-documents/orders/" + f.orderKey() + "/cancellation/issue";
        // Not cancelled: refused.
        mvc.perform(postEmpty(url, manager)).andExpect(status().isConflict());
        assertThat(count("invoice_documents")).isEqualTo(1L);
        cancelOrder(f);

        JsonNode first = readJson(mvc.perform(postEmpty(url, manager)).andExpect(status().isOk()).andReturn());
        assertThat(first.path("changed").asBoolean()).isTrue();
        JsonNode again = readJson(mvc.perform(postEmpty(url, manager)).andExpect(status().isOk()).andReturn());
        assertThat(again.path("changed").asBoolean()).isFalse();
        Map<String, Object> row = jdbc.queryForMap("select * from invoice_documents where kind = 'CANCEL'");
        assertThat(row.get("idempotency_key")).isEqualTo("b2c-inv-cnl:" + f.orderKey());
        assertThat(row.get("refund_id")).isNull();
        assertThat(row.get("original_document_id")).isEqualTo(doc(f.orderKey()).get("id"));
        JsonNode snapshot = json.readTree(row.get("snapshot").toString());
        assertThat(new BigDecimal(snapshot.path("totals").path("gross").asString())).isEqualByComparingTo(f.amount());
        assertThat(snapshot.path("lines")).hasSize(1);
        assertThat(auditCount("INVOICE_CREDIT_ISSUE_REQUESTED")).isEqualTo(1L);

        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeProvider().cancelCalls()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(2);
        assertThat(jdbc.queryForMap("select * from invoice_documents where kind = 'CANCEL'").get("status")).isEqualTo("ISSUED");
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("CANCELLED"); // the sales invoice is void now
        assertThat(count("invoice_documents")).isEqualTo(2L);

        // The invoice is void, so nothing may be credited on top of it.
        var refund = refund(f, "credit-cancel@example.test", false, Map.of(1, "1"));
        mvc.perform(postEmpty(issueUrl(refund), manager)).andExpect(status().isConflict());
        // The customer is told the invoice is void and finds the cancellation document next to it.
        JsonNode detail = customerOrder(f);
        assertThat(detail.path("invoice").path("status").asString()).isEqualTo("CANCELLED");
        assertThat(detail.path("creditDocuments")).hasSize(1);
        assertThat(detail.path("creditDocuments").get(0).path("kind").asString()).isEqualTo("CANCEL");
        assertThat(detail.path("creditDocuments").get(0).path("status").asString()).isEqualTo("ISSUED");
    }

    @Test
    void cancellationIsRefusedAfterAReturnDocumentOrWithoutAnIssuedInvoice() throws Exception {
        Cookie admin = staff("ADMIN");
        Fixture unissued = payOrder("credit-cancel-0@example.test", INDIVIDUAL, 1);
        cancelOrder(unissued);
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/orders/" + unissued.orderKey() + "/cancellation/issue", admin))
            .andExpect(status().isConflict());

        Fixture f = invoiced("credit-cancel-1@example.test", 2);
        var refund = refund(f, "credit-cancel-1@example.test", false, Map.of(1, "1"));
        mvc.perform(postEmpty(issueUrl(refund), admin)).andExpect(status().isOk());
        cancelOrder(f);
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/orders/" + f.orderKey() + "/cancellation/issue", admin))
            .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from invoice_documents where kind = 'CANCEL'", Long.class)).isZero();
    }

    @Test
    void cancellationTimeoutRecoversByQuery() throws Exception {
        Fixture f = invoiced("credit-cancel-timeout@example.test", 1);
        cancelOrder(f);
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/orders/" + f.orderKey() + "/cancellation/issue", staff("ADMIN")))
            .andExpect(status().isOk());
        fakeProvider().script(Step.TIMEOUT_STORED);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().cancelCalls()).isEqualTo(1);
        assertThat(fakeProvider().queryCalls()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(2);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("CANCELLED");
    }

    // ---- roles, ownership, downloads ---------------------------------------

    @Test
    void staffRolesAndAuditedDownloads() throws Exception {
        Fixture f = invoiced("credit-roles@example.test", 2);
        var refund = refund(f, "credit-roles@example.test", false, Map.of(1, "1"));
        Cookie support = staff("SUPPORT");
        Cookie content = staff("CONTENT");
        Cookie warehouse = staff("WAREHOUSE");
        String issue = issueUrl(refund);
        mvc.perform(postEmpty(issue, support)).andExpect(status().isForbidden());
        mvc.perform(postEmpty(issue, content)).andExpect(status().isForbidden());
        mvc.perform(postEmpty(issue, warehouse)).andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(issue).cookie(csrfCookie())
            .header(com.harf29.commerce.account.AccountCsrfFilter.HEADER_NAME, CSRF)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/credit-documents").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/credit-documents").cookie(warehouse)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/credit-documents")).andExpect(status().isUnauthorized());
        assertThat(count("invoice_documents")).isEqualTo(1L);

        Cookie manager = staff("MANAGEMENT");
        Cookie admin = staff("ADMIN");
        mvc.perform(postEmpty(issue, manager)).andExpect(status().isOk());
        String documentKey = (String) creditDoc(refund.refundKey()).get("document_key");
        String download = "/api/v1/admin/credit-documents/" + documentKey + "/document";
        mvc.perform(get(download).cookie(support)).andExpect(status().isConflict()); // not issued yet
        assertThat(worker.runOnce()).isEqualTo(1);

        for (Cookie cookie : List.of(admin, manager)) {
            MvcResult ok = mvc.perform(get(download).cookie(cookie)).andExpect(status().isOk()).andReturn();
            assertThat(ok.getResponse().getHeader("Cache-Control")).contains("no-store");
            assertThat(ok.getResponse().getHeader("Content-Disposition")).startsWith("attachment").contains("iade-faturasi-DEMO");
        }
        MvcResult pdf = mvc.perform(get(download).cookie(support)).andExpect(status().isOk()).andReturn();
        String text = new String(pdf.getResponse().getContentAsByteArray(), StandardCharsets.ISO_8859_1);
        assertThat(text).startsWith("%PDF-").contains("credit note").contains("Ref: " + doc(f.orderKey()).get("document_number"));
        MvcResult xml = mvc.perform(get(download + "?format=xml").cookie(support)).andExpect(status().isOk()).andReturn();
        assertThat(xml.getResponse().getContentAsString()).contains("gecerli=\"false\"").contains("tur=\"RETURN\"");
        mvc.perform(get(download + "?format=exe").cookie(support)).andExpect(status().isBadRequest());
        mvc.perform(get(download).cookie(warehouse)).andExpect(status().isForbidden());
        mvc.perform(get(download)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/credit-documents/icn_unknown/document").cookie(support)).andExpect(status().isNotFound());
        assertThat(auditCount("INVOICE_CREDIT_DOCUMENT_DOWNLOADED")).isEqualTo(4L);
        String metadata = jdbc.queryForObject("select metadata::text from staff_audit_events where action = 'INVOICE_CREDIT_DOCUMENT_DOWNLOADED' limit 1", String.class);
        assertThat(metadata).contains("RETURN").doesNotContain("Fatura Test");
    }

    @Test
    void customerDownloadsOnlyTheirOwnCreditDocument() throws Exception {
        Fixture a = invoiced("credit-own-a@example.test", 2);
        Fixture b = invoiced("credit-own-b@example.test", 2);
        var refundA = refund(a, "credit-own-a@example.test", false, Map.of(1, "1"));
        queue(refundA);
        assertThat(worker.runOnce()).isEqualTo(1);
        String keyA = (String) creditDoc(refundA.refundKey()).get("document_key");
        String urlA = "/api/v1/account/orders/" + a.orderKey() + "/credit-documents/" + keyA + "/document";

        MvcResult ok = mvc.perform(get(urlA).cookie(sessionCookie(a.session()))).andExpect(status().isOk()).andReturn();
        byte[] pdf = ok.getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(ok.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(ok.getResponse().getHeader("Cache-Control")).contains("no-store");
        assertThat(ok.getResponse().getHeader("Content-Disposition")).startsWith("attachment").contains("iade-faturasi-DEMO");

        // Another customer: the document, the order and an unknown key are all indistinguishable "not found".
        mvc.perform(get(urlA).cookie(sessionCookie(b.session()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/account/orders/" + b.orderKey() + "/credit-documents/" + keyA + "/document")
            .cookie(sessionCookie(b.session()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/account/orders/" + b.orderKey() + "/credit-documents/" + keyA + "/document")
            .cookie(sessionCookie(a.session()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/account/orders/" + a.orderKey() + "/credit-documents/icn_unknown/document")
            .cookie(sessionCookie(a.session()))).andExpect(status().isNotFound());
        mvc.perform(get(urlA)).andExpect(status().isUnauthorized());
        // The sales-invoice endpoint never serves a credit document.
        mvc.perform(get("/api/v1/account/orders/" + a.orderKey() + "/invoice/document").cookie(sessionCookie(a.session())))
            .andExpect(status().isOk());

        JsonNode credits = customerOrder(a).path("creditDocuments");
        assertThat(credits).hasSize(1);
        JsonNode credit = credits.get(0);
        assertThat(credit.path("kind").asString()).isEqualTo("RETURN");
        assertThat(credit.path("status").asString()).isEqualTo("ISSUED");
        assertThat(credit.path("documentAvailable").asBoolean()).isTrue();
        assertThat(credit.path("documentKey").asString()).isEqualTo(keyA);
        assertThat(new BigDecimal(credit.path("amount").asString())).isEqualByComparingTo("100.00");
        assertThat(credits.toString()).doesNotContain("DEMO").doesNotContain("b2c-inv").doesNotContain("fake_").doesNotContain("rf_");
        assertThat(customerOrder(b).path("creditDocuments")).isEmpty();

        // The KVKK data export lists the credit document's metadata (kind, status, number), never its files.
        String export = mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(a.session())))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode exported = json.readTree(export).path("invoiceDocuments");
        assertThat(exported).hasSize(2);
        assertThat(List.of(exported.get(0).path("kind").asString(), exported.get(1).path("kind").asString()))
            .containsExactlyInAnyOrder("SALE", "RETURN");
        assertThat(export).doesNotContain("%PDF").doesNotContain("\"content\"").doesNotContain("sha256").doesNotContain("snapshot");
    }

    @Test
    void customerSeesPreparingWhileQueuedAndNoDownload() throws Exception {
        Fixture f = invoiced("credit-prep@example.test", 2);
        var refund = refund(f, "credit-prep@example.test", false, Map.of(1, "1"));
        queue(refund);
        String key = (String) creditDoc(refund.refundKey()).get("document_key");
        JsonNode credit = customerOrder(f).path("creditDocuments").get(0);
        assertThat(credit.path("status").asString()).isEqualTo("PREPARING");
        assertThat(credit.path("documentAvailable").asBoolean()).isFalse();
        assertThat(credit.path("message").asString()).isEqualTo("İade faturanız hazırlanıyor.");
        mvc.perform(get("/api/v1/account/orders/" + f.orderKey() + "/credit-documents/" + key + "/document")
            .cookie(sessionCookie(f.session()))).andExpect(status().isNotFound());
    }

    // ---- admin overview ------------------------------------------------------

    @Test
    void overviewListsIssuableWorkAndDocumentsWithoutPersonalData() throws Exception {
        Fixture f = invoiced("credit-overview@example.test", 2);
        var refund = refund(f, "credit-overview@example.test", true, Map.of(1, "1"));
        var goodwill = refunds.requestGoodwill(refundStaff(), f.orderKey(), new RefundService.GoodwillInput(
            "req-" + UUID.randomUUID(), new BigDecimal("5.00"), "OTHER", "özür için telafi"));
        jdbc.update("update payment_refunds set status = 'SUCCEEDED' where refund_key = ?", goodwill.refundKey());
        Cookie manager = staff("MANAGEMENT");
        JsonNode overview = readJson(mvc.perform(get("/api/v1/admin/credit-documents").cookie(manager)).andExpect(status().isOk()).andReturn());
        assertThat(overview.path("providerConfigured").asBoolean()).isTrue();
        assertThat(overview.path("autoIssue").asBoolean()).isFalse();
        assertThat(overview.path("items")).hasSize(1); // goodwill refunds never appear
        JsonNode row = overview.path("items").get(0);
        assertThat(row.path("kind").asString()).isEqualTo("RETURN");
        assertThat(row.path("reference").asString()).isEqualTo(refund.refundKey());
        assertThat(row.path("orderKey").asString()).isEqualTo(f.orderKey());
        assertThat(row.path("canIssue").asBoolean()).isTrue();
        assertThat(row.path("documentStatus").isNull()).isTrue();
        assertThat(new BigDecimal(row.path("amount").asString())).isEqualByComparingTo("179.90");

        mvc.perform(postEmpty(issueUrl(refund), manager)).andExpect(status().isOk());
        assertThat(worker.runOnce()).isEqualTo(1);
        String body = mvc.perform(get("/api/v1/admin/credit-documents").cookie(manager))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode issued = json.readTree(body).path("items").get(0);
        assertThat(issued.path("documentStatus").asString()).isEqualTo("ISSUED");
        assertThat(issued.path("documentNumber").asString()).startsWith("DEMO");
        assertThat(issued.path("documentKey").asString()).startsWith("icn_");
        assertThat(issued.path("originalDocumentNumber").asString()).startsWith("DEMO");
        assertThat(issued.path("canIssue").asBoolean()).isFalse();
        assertThat(body).doesNotContain("Fatura Mahallesi").doesNotContain("Fatura Test").doesNotContain("taxId")
            .doesNotContain("credit-overview@example.test");

        cancelOrder(f); // a return document exists, so a cancellation is listed but blocked
        JsonNode both = readJson(mvc.perform(get("/api/v1/admin/credit-documents").cookie(manager)).andExpect(status().isOk()).andReturn());
        JsonNode cancel = null;
        for (JsonNode item : both.path("items")) if ("CANCEL".equals(item.path("kind").asString())) cancel = item;
        assertThat(cancel).isNotNull();
        assertThat(cancel.path("canIssue").asBoolean()).isFalse();
        assertThat(cancel.path("blockedReason").asString()).contains("iade faturası var");
    }

    @Test
    void healthCheckCountsQueuedCreditDocuments() throws Exception {
        Fixture f = invoiced("credit-health@example.test", 2);
        var refund = refund(f, "credit-health@example.test", false, Map.of(1, "1"));
        queue(refund);
        var check = health.report().checks().stream().filter(c -> c.key().equals("invoice_documents")).findFirst().orElseThrow();
        assertThat(check.metrics().get("pending")).isEqualTo(1L);
    }

    // ---- database guarantees ---------------------------------------------------

    @Test
    void databaseRejectsASecondDocumentPerRefundOrOrderAndLaterSnapshotChanges() throws Exception {
        Fixture f = invoiced("credit-db@example.test", 2);
        var refund = refund(f, "credit-db@example.test", false, Map.of(1, "1"));
        queue(refund);
        Map<String, Object> row = creditDoc(refund.refundKey());
        long orderId = orderId(f.orderKey());
        long prep = jdbc.queryForObject("select id from invoice_preparations where order_id = ?", Long.class, orderId);
        long sale = (Long) doc(f.orderKey()).get("id");
        long refundId = jdbc.queryForObject("select id from payment_refunds where refund_key = ?", Long.class, refund.refundKey());

        // Second RETURN for the same refund (even with another key).
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
            insert into invoice_documents(order_id, preparation_id, kind, idempotency_key, trigger_source, document_key,
                original_document_id, refund_id, snapshot)
            values (?, ?, 'RETURN', 'b2c-inv-ret:other', 'MANUAL', 'icn_other', ?, ?, '{}'::jsonb)
            """, orderId, prep, sale, refundId)).isInstanceOf(DataAccessException.class);
        // Kind/link combinations that make no sense.
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
            insert into invoice_documents(order_id, preparation_id, kind, idempotency_key, trigger_source)
            values (?, ?, 'RETURN', 'b2c-inv-ret:nolinks', 'MANUAL')
            """, orderId, prep)).isInstanceOf(DataAccessException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
            insert into invoice_documents(order_id, preparation_id, kind, idempotency_key, trigger_source, document_key,
                original_document_id, snapshot)
            values (?, ?, 'REFUND', 'b2c-inv-x', 'MANUAL', 'icn_x', ?, '{}'::jsonb)
            """, orderId, prep, sale)).isInstanceOf(DataAccessException.class);
        // The snapshot, the refund and the original are fixed once created; status still moves.
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            jdbc.update("update invoice_documents set snapshot = '{}'::jsonb where id = ?", row.get("id")))
            .isInstanceOf(DataAccessException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            jdbc.update("update invoice_documents set refund_id = null, kind = 'SALE' where id = ?", row.get("id")))
            .isInstanceOf(DataAccessException.class);
        assertThat(jdbc.update("update invoice_documents set attempts = attempts where id = ?", row.get("id"))).isEqualTo(1);
        assertThat(count("invoice_documents")).isEqualTo(2L);
    }

    @Test
    void fakeProviderRefusesAnUnknownOriginalDocument() throws Exception {
        Fixture f = invoiced("credit-orig@example.test", 2);
        var refund = refund(f, "credit-orig@example.test", false, Map.of(1, "1"));
        queue(refund);
        fakeProvider().reset(); // provider forgot the sales invoice
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = creditDoc(refund.refundKey());
        assertThat(row.get("status")).isEqualTo("REJECTED");
        assertThat(row.get("error_code")).isEqualTo("fake_original_not_found");
    }

    // ---- helpers -----------------------------------------------------------

    /** A paid order with a billing profile and an ISSUED demo sales invoice. */
    private Fixture invoiced(String email, int quantity) throws Exception {
        Fixture f = payOrder(email, INDIVIDUAL, quantity);
        assertThat(documents.enqueue(orderId(f.orderKey()), "MANUAL", null)).isTrue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED");
        return f;
    }

    private static String issueUrl(RefundService.RefundView refund) {
        return "/api/v1/admin/credit-documents/refunds/" + refund.refundKey() + "/issue";
    }

    private void queue(RefundService.RefundView refund) {
        assertThat(credits.createReturn(
            jdbc.queryForObject("select order_id from payment_refunds where refund_key = ?", Long.class, refund.refundKey()),
            refund.refundKey(), "MANUAL", null).created()).isTrue();
    }

    private Map<String, Object> creditDoc(String refundKey) {
        return jdbc.queryForMap("""
            select d.* from invoice_documents d join payment_refunds r on r.id = d.refund_id
            where r.refund_key = ? and d.kind = 'RETURN'
            """, refundKey);
    }

    private void cancelOrder(Fixture f) {
        jdbc.update("update commerce_orders set fulfilment_status = 'CANCELLED' where order_key = ?", f.orderKey());
    }
}
