package com.harf29.commerce.invoicing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.invoicing.FakeInvoiceGateway.Step;
import com.harf29.commerce.system.SystemHealthService;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;

class InvoiceDocumentIntegrationTests extends InvoiceTestBase {
    @DynamicPropertySource
    static void providerProperties(DynamicPropertyRegistry registry) {
        registry.add("invoicing.provider", () -> "fake");
    }

    @Autowired SystemHealthService health;

    // ---- enqueue ---------------------------------------------------------

    @Test
    void autoIssueIsOffByDefaultAndStaffIssueManually() throws Exception {
        Fixture f = payOrder("inv-manual@example.test", INDIVIDUAL);
        assertThat(count("invoice_documents")).isZero();
        assertThat(jdbc.queryForObject("select status from invoice_preparations", String.class)).isEqualTo("WAITING_PROVIDER");

        Cookie manager = staff("MANAGEMENT");
        JsonNode first = readJson(mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/issue", manager))
            .andExpect(status().isOk()).andReturn());
        assertThat(first.path("changed").asBoolean()).isTrue();
        JsonNode again = readJson(mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/issue", manager))
            .andExpect(status().isOk()).andReturn());
        assertThat(again.path("changed").asBoolean()).isFalse();
        assertThat(count("invoice_documents")).isEqualTo(1L);
        assertThat(doc(f.orderKey()).get("trigger_source")).isEqualTo("MANUAL");
        assertThat(auditCount("INVOICE_ISSUE_REQUESTED")).isEqualTo(1L);
        assertThat(doc(f.orderKey()).get("idempotency_key")).isEqualTo("b2c-inv:" + f.orderKey());
    }

    @Test
    void autoIssueQueuesOnceAfterPaymentAndWorkerIssuesFromSnapshots() throws Exception {
        invoiceProperties.setAutoIssue(true);
        Fixture f = payOrder("inv-auto@example.test", INDIVIDUAL);
        assertThat(count("invoice_documents")).isEqualTo(1L);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("PENDING");
        assertThat(doc(f.orderKey()).get("trigger_source")).isEqualTo("AUTO");
        java.math.BigDecimal snapshotUnit = jdbc.queryForObject("select unit_gross from commerce_order_lines", java.math.BigDecimal.class);
        jdbc.update("update catalog_skus set public_price = 999.00 where sku_code = 'PAY-SKU-1'");
        jdbc.update("update catalog_products set name = 'Renamed live product'");
        jdbc.update("update customer_addresses set recipient_name = 'Sonradan Değişen'");

        assertThat(worker.runOnce()).isEqualTo(1);
        Map<String, Object> row = doc(f.orderKey());
        assertThat(row.get("status")).isEqualTo("ISSUED");
        assertThat((String) row.get("document_number")).startsWith("DEMO");
        assertThat(row.get("ettn")).isNotNull();
        assertThat(row.get("provider_id")).isEqualTo("fake");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat(row.get("last_error")).isNull();
        assertThat(count("invoice_document_files")).isEqualTo(2L);

        var payload = fakeProvider().lastPayload();
        assertThat(payload.idempotencyKey()).isEqualTo("b2c-inv:" + f.orderKey());
        assertThat(payload.grandTotal()).isEqualByComparingTo(f.amount());
        assertThat(payload.lines().getFirst().unitGross()).isEqualByComparingTo(snapshotUnit);
        assertThat(payload.lines().getFirst().productName()).isEqualTo("Pay Product");
        assertThat(payload.shippingAddress().toString()).contains("Fatura Test Kullanıcı");
        assertThat(auditCount("INVOICE_ISSUED")).isEqualTo(1L);

        assertThat(worker.runOnce()).isZero();
        assertThat(fakeProvider().issueCalls()).isEqualTo(1);
        assertThat(documents.enqueue(orderId(f.orderKey()), "AUTO", null)).isFalse();
        assertThat(count("invoice_documents")).isEqualTo(1L);
    }

    @Test
    void unpaidAndLegacyOrdersNeverGetAutomaticDocuments() throws Exception {
        invoiceProperties.setAutoIssue(true);
        Fixture unpaid = fixture("inv-unpaid@example.test");
        assertThat(documents.enqueue(orderId(unpaid.orderKey()), "AUTO", null)).isFalse();
        Fixture legacy = payOrder("inv-legacy@example.test", null);
        assertThat(jdbc.queryForObject("select status from invoice_preparations where order_id = ?", String.class, orderId(legacy.orderKey())))
            .isEqualTo("NEEDS_INFORMATION");
        assertThat(count("invoice_documents")).isZero();
        Cookie admin = staff("ADMIN");
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + legacy.orderKey() + "/issue", admin)).andExpect(status().isConflict());
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + unpaid.orderKey() + "/issue", admin)).andExpect(status().isConflict());
        assertThat(count("invoice_documents")).isZero();
    }

    @Test
    void concurrentManualAndAutomaticTriggersIssueExactlyOnce() throws Exception {
        invoiceProperties.setAutoIssue(true);
        Fixture f = payOrder("inv-race@example.test", INDIVIDUAL);
        jdbc.update("delete from invoice_documents"); // payment already auto-queued once; race the triggers on a clean slate
        long staffId = seedStaff("race-admin@example.test", "InvStaffPass-123", "ADMIN");
        long orderId = orderId(f.orderKey());
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int n = i;
            futures.add(pool.submit(() -> {
                start.await();
                if (n % 2 == 0) documents.issueManually(staffId, f.orderKey());
                else documents.enqueueAutoIfEnabled(orderId);
                return null;
            }));
        }
        start.countDown();
        for (Future<?> future : futures) future.get();
        pool.shutdown();
        assertThat(count("invoice_documents")).isEqualTo(1L);
        assertThat(auditCount("INVOICE_ISSUE_REQUESTED")).isLessThanOrEqualTo(1L);

        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeProvider().issueCalls()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(1);
    }

    // ---- timeouts, rejections, retries -----------------------------------

    @Test
    void timeoutAfterProviderStoredTheDocumentIsRecoveredByQueryWithoutSecondIssue() throws Exception {
        Fixture f = issueRequested("inv-timeout-stored@example.test");
        fakeProvider().script(Step.TIMEOUT_STORED);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED");
        assertThat(fakeProvider().issueCalls()).isEqualTo(1);
        assertThat(fakeProvider().queryCalls()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(1);
        assertThat(doc(f.orderKey()).get("document_number")).isEqualTo("DEMO000000001");
    }

    @Test
    void timeoutWhenStatusQueryAlsoFailsStaysUnknownAndNextRunQueriesBeforeAnyResend() throws Exception {
        Fixture f = issueRequested("inv-timeout-unknown@example.test");
        fakeProvider().script(Step.TIMEOUT_STORED).failNextQueries(1);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = doc(f.orderKey());
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("outcome_unknown")).isEqualTo(true);
        assertThat(row.get("error_class")).isEqualTo("TIMEOUT");
        assertThat(row.get("error_code")).isEqualTo("fake_timeout");

        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().issueCalls()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(1);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED");
    }

    @Test
    void timeoutWithNothingStoredIsRetriedAndStillProducesOneDocument() throws Exception {
        Fixture f = issueRequested("inv-timeout-nothing@example.test");
        fakeProvider().script(Step.TIMEOUT_NOT_STORED);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = doc(f.orderKey());
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("outcome_unknown")).isEqualTo(false);
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().documentCount()).isEqualTo(1);
        assertThat(fakeProvider().issueCalls()).isEqualTo(2);
    }

    @Test
    void expiredLeaseIsTreatedAsUnknownAndQueriedFirst() throws Exception {
        Fixture f = issueRequested("inv-lease@example.test");
        // A worker died after the provider stored the document: expired lease on an IN_PROGRESS row.
        fakeProvider().issue(null, "b2c-inv:" + f.orderKey());
        jdbc.update("""
            update invoice_documents set status = 'IN_PROGRESS', locked_by = 'dead-worker', attempts = 1,
                lease_expires_at = now() - interval '1 minute' where order_id = ?
            """, orderId(f.orderKey()));
        int issueCallsBefore = fakeProvider().issueCalls();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().issueCalls()).isEqualTo(issueCallsBefore);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED");
        assertThat(fakeProvider().documentCount()).isEqualTo(1);
    }

    @Test
    void providerStillProcessingIsPolledByQueryNotReissued() throws Exception {
        Fixture f = issueRequested("inv-processing@example.test");
        fakeProvider().script(Step.PROCESSING);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = doc(f.orderKey());
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("outcome_unknown")).isEqualTo(true);
        assertThat(row.get("error_class")).isEqualTo("PROCESSING");
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().issueCalls()).isEqualTo(1);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED");
    }

    @Test
    void rejectionNeedsAPersonWhileTransientFailuresBackOffAndRecover() throws Exception {
        Fixture rejected = issueRequested("inv-rejected@example.test");
        fakeProvider().script(Step.REJECTION);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> row = doc(rejected.orderKey());
        assertThat(row.get("status")).isEqualTo("REJECTED");
        assertThat(row.get("error_class")).isEqualTo("REJECTED");
        assertThat(row.get("error_code")).isEqualTo("fake_rejected");
        assertThat((String) row.get("last_error")).doesNotContain("@").doesNotContain("Fatura Test");
        makeDue();
        assertThat(worker.runOnce()).isZero(); // REJECTED is never picked up automatically
        assertThat(fakeProvider().issueCalls()).isEqualTo(1);

        Cookie admin = staff("ADMIN");
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + rejected.orderKey() + "/retry", admin)).andExpect(status().isOk());
        assertThat(auditCount("INVOICE_RETRY")).isEqualTo(1L);
        assertThat(doc(rejected.orderKey()).get("attempts")).isEqualTo(0);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(doc(rejected.orderKey()).get("status")).isEqualTo("ISSUED");

        Fixture transientFailure = issueRequested("inv-transient@example.test");
        fakeProvider().script(Step.TRANSIENT_FAILURE);
        assertThat(worker.runOnce()).isZero();
        Map<String, Object> failed = doc(transientFailure.orderKey());
        assertThat(failed.get("status")).isEqualTo("FAILED");
        assertThat(failed.get("error_class")).isEqualTo("TRANSIENT");
        assertThat(failed.get("outcome_unknown")).isEqualTo(false);
        assertThat(jdbc.queryForObject("select next_attempt_at > now() from invoice_documents where order_id = ?", Boolean.class,
            orderId(transientFailure.orderKey()))).isTrue();
        assertThat(worker.runOnce()).isZero(); // backoff not elapsed
        makeDue();
        assertThat(worker.runOnce()).isEqualTo(1);
    }

    @Test
    void exhaustedAttemptsBecomeDeadAndAnOperatorCanRetry() throws Exception {
        Fixture f = issueRequested("inv-dead@example.test");
        fakeProvider().script(Step.TRANSIENT_FAILURE, Step.TRANSIENT_FAILURE, Step.TRANSIENT_FAILURE);
        for (int i = 0; i < 3; i++) {
            makeDue();
            assertThat(worker.runOnce()).isZero();
        }
        Map<String, Object> row = doc(f.orderKey());
        assertThat(row.get("status")).isEqualTo("DEAD");
        assertThat(row.get("attempts")).isEqualTo(3);
        makeDue();
        assertThat(worker.runOnce()).isZero();
        assertThat(fakeProvider().issueCalls()).isEqualTo(3);

        assertThat(health.report().checks().stream().filter(c -> c.key().equals("invoice_documents")).findFirst().orElseThrow().status())
            .isNotEqualTo(SystemHealthService.Level.ok);

        Cookie manager = staff("MANAGEMENT");
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/retry", manager)).andExpect(status().isOk());
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED");
        JsonNode second = readJson(mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/retry", manager))
            .andExpect(status().isOk()).andReturn());
        assertThat(second.path("changed").asBoolean()).isFalse();
    }

    // ---- download --------------------------------------------------------

    @Test
    void customerDownloadsOnlyOwnDocumentAndOtherCustomersGetNotFound() throws Exception {
        Fixture a = issueRequested("inv-a@example.test");
        Fixture b = issueRequested("inv-b@example.test");
        assertThat(worker.runOnce()).isEqualTo(2);
        String urlA = "/api/v1/account/orders/" + a.orderKey() + "/invoice/document";
        String urlB = "/api/v1/account/orders/" + b.orderKey() + "/invoice/document";

        MvcResult ok = mvc.perform(get(urlA).cookie(sessionCookie(a.session()))).andExpect(status().isOk()).andReturn();
        byte[] pdf = ok.getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(ok.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(ok.getResponse().getHeader("Cache-Control")).contains("no-store");
        assertThat(ok.getResponse().getHeader("Content-Disposition")).startsWith("attachment").contains("fatura-DEMO");
        assertThat(new String(pdf, StandardCharsets.ISO_8859_1)).contains(String.valueOf(doc(a.orderKey()).get("document_number")));

        mvc.perform(get(urlB).cookie(sessionCookie(a.session()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/account/orders/ord_unknown/invoice/document").cookie(sessionCookie(a.session())))
            .andExpect(status().isNotFound());
        mvc.perform(get(urlA)).andExpect(status().isUnauthorized());
        mvc.perform(get(urlA).cookie(sessionCookie(b.session()))).andExpect(status().isNotFound());
        mvc.perform(get(urlB).cookie(sessionCookie(b.session()))).andExpect(status().isOk());
    }

    @Test
    void staffRolesAndAuditedDownloads() throws Exception {
        Fixture f = issueRequested("inv-staff@example.test");
        String url = "/api/v1/admin/invoices/" + f.orderKey() + "/document";
        Cookie support = staff("SUPPORT");
        mvc.perform(get(url).cookie(support)).andExpect(status().isConflict()); // not issued yet
        assertThat(worker.runOnce()).isEqualTo(1);

        for (String role : List.of("ADMIN", "MANAGEMENT")) {
            MvcResult ok = mvc.perform(get(url).cookie(staff(role))).andExpect(status().isOk()).andReturn();
            assertThat(ok.getResponse().getHeader("Cache-Control")).contains("no-store");
        }
        mvc.perform(get(url).cookie(support)).andExpect(status().isOk());
        assertThat(auditCount("INVOICE_DOCUMENT_DOWNLOADED")).isEqualTo(3L);
        String metadata = jdbc.queryForObject("select metadata::text from staff_audit_events where action = 'INVOICE_DOCUMENT_DOWNLOADED' limit 1", String.class);
        assertThat(metadata).contains("PDF").doesNotContain("Fatura Test");

        MvcResult xml = mvc.perform(get(url + "?format=xml").cookie(support)).andExpect(status().isOk()).andReturn();
        assertThat(xml.getResponse().getContentType()).isEqualTo("application/xml");
        assertThat(xml.getResponse().getContentAsString()).contains("gecerli=\"false\"");
        mvc.perform(get(url + "?format=exe").cookie(support)).andExpect(status().isBadRequest());
        mvc.perform(get(url).cookie(staff("WAREHOUSE"))).andExpect(status().isForbidden());
        mvc.perform(get(url)).andExpect(status().isUnauthorized());

        Cookie content = staff("CONTENT");
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/issue", support)).andExpect(status().isForbidden());
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/retry", content)).andExpect(status().isForbidden());
    }

    @Test
    void missingFilesAreFetchedLazilyAndAFailedFetchDoesNotUndoIssuance() throws Exception {
        Fixture f = issueRequested("inv-lazy@example.test");
        fakeProvider().failNextFetches(2);
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("ISSUED");
        assertThat(count("invoice_document_files")).isZero();
        assertThat(customerOrder(f).path("invoice").path("documentAvailable").asBoolean()).isFalse();

        MvcResult ok = mvc.perform(get("/api/v1/account/orders/" + f.orderKey() + "/invoice/document")
            .cookie(sessionCookie(f.session()))).andExpect(status().isOk()).andReturn();
        assertThat(ok.getResponse().getContentAsByteArray().length).isGreaterThan(100);
        assertThat(count("invoice_document_files")).isEqualTo(1L);
        int fetches = fakeProvider().fetchCalls();
        mvc.perform(get("/api/v1/account/orders/" + f.orderKey() + "/invoice/document")
            .cookie(sessionCookie(f.session()))).andExpect(status().isOk());
        assertThat(fakeProvider().fetchCalls()).isEqualTo(fetches); // served from storage now
    }

    @Test
    void oversizedOrMalformedProviderFilesAreNeverStored() throws Exception {
        Fixture f = issueRequested("inv-bad-file@example.test");
        assertThat(worker.runOnce()).isEqualTo(1);
        long id = (Long) doc(f.orderKey()).get("id");
        jdbc.update("delete from invoice_document_files");
        assertThat(documents.storeFile(id, new InvoiceGateway.DocumentFile(InvoiceGateway.DocumentFormat.PDF, "not a pdf at all".getBytes()))).isFalse();
        invoiceProperties.setMaxDocumentBytes(2048);
        try {
            byte[] big = new byte[4096];
            System.arraycopy("%PDF-1.4".getBytes(), 0, big, 0, 8);
            assertThat(documents.storeFile(id, new InvoiceGateway.DocumentFile(InvoiceGateway.DocumentFormat.PDF, big))).isFalse();
            assertThat(documents.storeFile(id, new InvoiceGateway.DocumentFile(InvoiceGateway.DocumentFormat.PDF, new byte[0]))).isFalse();
        } finally {
            invoiceProperties.setMaxDocumentBytes(5 * 1024 * 1024);
        }
        assertThat(count("invoice_document_files")).isZero();
    }

    // ---- customer view / privacy -----------------------------------------

    @Test
    void customerSeesPreparingThenIssuedAndDataExportHasMetadataNotFiles() throws Exception {
        Fixture f = issueRequested("inv-view@example.test");
        JsonNode preparing = customerOrder(f).path("invoice");
        assertThat(preparing.path("status").asString()).isEqualTo("PREPARING");
        assertThat(preparing.path("message").asString()).isEqualTo("Faturanız hazırlanıyor.");
        assertThat(preparing.path("documentAvailable").asBoolean()).isFalse();
        assertThat(preparing.toString()).doesNotContain("DEMO").doesNotContain("b2c-inv").doesNotContain("fake_");

        assertThat(worker.runOnce()).isEqualTo(1);
        JsonNode issued = customerOrder(f).path("invoice");
        assertThat(issued.path("status").asString()).isEqualTo("ISSUED");
        assertThat(issued.path("message").asString()).startsWith("Faturanız düzenlendi");
        assertThat(issued.path("documentAvailable").asBoolean()).isTrue();

        String export = mvc.perform(get("/api/v1/account/data-export").cookie(sessionCookie(f.session())))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode invoices = json.readTree(export).path("invoiceDocuments");
        assertThat(invoices).hasSize(1);
        assertThat(invoices.get(0).path("orderKey").asString()).isEqualTo(f.orderKey());
        assertThat(invoices.get(0).path("documentNumber").asString()).startsWith("DEMO");
        assertThat(export).doesNotContain("%PDF").doesNotContain("\"content\"").doesNotContain("sha256");
    }

    // ---- admin overview --------------------------------------------------

    @Test
    void adminOverviewShowsDocumentStateWithoutPersonalData() throws Exception {
        Fixture f = issueRequested("inv-overview@example.test");
        fakeProvider().script(Step.REJECTION);
        worker.runOnce();
        String body = mvc.perform(get("/api/v1/admin/invoices").cookie(staff("MANAGEMENT")))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode overview = json.readTree(body);
        assertThat(overview.path("providerConfigured").asBoolean()).isTrue();
        JsonNode row = overview.path("items").get(0);
        assertThat(row.path("orderKey").asString()).isEqualTo(f.orderKey());
        assertThat(row.path("documentStatus").asString()).isEqualTo("REJECTED");
        assertThat(row.path("errorClass").asString()).isEqualTo("REJECTED");
        assertThat(row.path("errorCode").asString()).isEqualTo("fake_rejected");
        assertThat(body).doesNotContain("Fatura Mahallesi").doesNotContain("taxId");
    }

    // ---- corrections -----------------------------------------------------

    @Test
    void correctionIsAdminOnlyAuditedMaskedAndBlockedAfterIssue() throws Exception {
        Fixture f = payOrder("inv-correct@example.test", null);
        String url = "/api/v1/admin/invoices/" + f.orderKey() + "/billing-correction";
        Map<String, Object> business = Map.of("type", "BUSINESS", "companyName", "Düzeltme Ltd.", "taxOffice", "Konak",
            "taxId", "1234567890", "reason", "Müşteri e-posta ile kurumsal fatura istedi, dekont doğrulandı.");
        mvc.perform(postJson(url, staff("MANAGEMENT"), business)).andExpect(status().isForbidden());
        mvc.perform(postJson(url, staff("SUPPORT"), business)).andExpect(status().isForbidden());

        Cookie admin = staff("ADMIN");
        mvc.perform(postJson(url, admin, Map.of("type", "BUSINESS", "companyName", "X", "taxOffice", "Y", "taxId", "12", "reason", "yeterince uzun gerekçe")))
            .andExpect(status().isBadRequest());
        mvc.perform(postJson(url, admin, Map.of("type", "INDIVIDUAL", "reason", "kısa"))).andExpect(status().isBadRequest());
        assertThat(count("invoice_billing_corrections")).isZero();

        JsonNode done = readJson(mvc.perform(postJson(url, admin, business)).andExpect(status().isOk()).andReturn());
        assertThat(done.path("changed").asBoolean()).isTrue();
        assertThat(done.path("preparationStatus").asString()).isEqualTo("WAITING_PROVIDER");
        assertThat(jdbc.queryForObject("select billing_profile_snapshot->>'companyName' from commerce_orders where order_key = ?",
            String.class, f.orderKey())).isEqualTo("Düzeltme Ltd.");
        assertThat(jdbc.queryForObject("select status from invoice_preparations where order_id = ?", String.class, orderId(f.orderKey())))
            .isEqualTo("WAITING_PROVIDER");

        Map<String, Object> correction = jdbc.queryForMap("select * from invoice_billing_corrections");
        assertThat(correction.get("reason").toString()).contains("kurumsal fatura");
        assertThat(correction.get("before_summary").toString()).contains("missing");
        String after = correction.get("after_summary").toString();
        assertThat(after).contains("********90").doesNotContain("1234567890").doesNotContain("Düzeltme");
        assertThat(correction.get("staff_account_id")).isNotNull();
        String audit = jdbc.queryForObject("select metadata::text from staff_audit_events where action = 'INVOICE_BILLING_CORRECTED'", String.class);
        assertThat(audit).contains("changedFields").contains("taxId").contains("reason").doesNotContain("1234567890").doesNotContain("Düzeltme Ltd");

        // Same values again: nothing changes, nothing is audited twice.
        JsonNode noop = readJson(mvc.perform(postJson(url, admin, business)).andExpect(status().isOk()).andReturn());
        assertThat(noop.path("changed").asBoolean()).isFalse();
        assertThat(auditCount("INVOICE_BILLING_CORRECTED")).isEqualTo(1L);

        // Now it can be issued with the corrected data.
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/issue", admin)).andExpect(status().isOk());
        assertThat(worker.runOnce()).isEqualTo(1);
        assertThat(fakeProvider().lastPayload().billingProfile().path("companyName").asString()).isEqualTo("Düzeltme Ltd.");

        mvc.perform(postJson(url, admin, Map.of("type", "INDIVIDUAL", "reason", "Fatura kesildikten sonra değiştirme denemesi.")))
            .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select billing_profile_snapshot->>'type' from commerce_orders where order_key = ?",
            String.class, f.orderKey())).isEqualTo("BUSINESS");
    }

    @Test
    void correctionAfterRejectionIsAllowedButNotWhileInProgress() throws Exception {
        Fixture f = issueRequested("inv-correct-rej@example.test");
        fakeProvider().script(Step.REJECTION);
        worker.runOnce();
        assertThat(doc(f.orderKey()).get("status")).isEqualTo("REJECTED");
        Cookie admin = staff("ADMIN");
        String url = "/api/v1/admin/invoices/" + f.orderKey() + "/billing-correction";
        mvc.perform(postJson(url, admin, Map.of("type", "INDIVIDUAL", "taxId", "12345678901",
            "reason", "Sağlayıcı kimlik numarasını reddetti, müşteriden doğrusu alındı."))).andExpect(status().isOk());

        jdbc.update("update invoice_documents set status = 'IN_PROGRESS', locked_by = 'w', lease_expires_at = now() + interval '5 minutes' where order_id = ?",
            orderId(f.orderKey()));
        mvc.perform(postJson(url, admin, Map.of("type", "INDIVIDUAL", "taxId", "10987654321",
            "reason", "Düzeltme denemesi, fatura düzenlenirken."))).andExpect(status().isConflict());
    }

    // ---- health ----------------------------------------------------------

    @Test
    void healthCheckCountsWaitingAndDeadDocuments() throws Exception {
        Fixture f = issueRequested("inv-health@example.test");
        var check = health.report().checks().stream().filter(c -> c.key().equals("invoice_documents")).findFirst().orElseThrow();
        assertThat(check.metrics().get("pending")).isEqualTo(1L);
        assertThat(check.status()).isEqualTo(SystemHealthService.Level.ok);
        assertThat(check.href()).isEqualTo("/faturalar");
    }

    // ---- helpers ---------------------------------------------------------

    /** A paid order with a billing profile and a queued (not yet issued) SALE document. */
    private Fixture issueRequested(String email) throws Exception {
        Fixture f = payOrder(email, INDIVIDUAL);
        assertThat(documents.enqueue(orderId(f.orderKey()), "MANUAL", null)).isTrue();
        return f;
    }
}
