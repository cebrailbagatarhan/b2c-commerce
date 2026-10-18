package com.harf29.commerce.invoicing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** Default configuration (INVOICE_PROVIDER unset): nothing may ever look issued. */
class InvoiceDisabledProviderIntegrationTests extends InvoiceTestBase {
    @DynamicPropertySource
    static void providerProperties(DynamicPropertyRegistry registry) {
        registry.add("invoicing.provider", () -> "disabled");
    }

    @Test
    void disabledProviderKeepsJobsWaitingWithAReasonAndNeverBurnsAttempts() throws Exception {
        assertThat(invoiceGateway).isInstanceOf(DisabledInvoiceGateway.class);
        invoiceProperties.setAutoIssue(true);
        Fixture f = payOrder("inv-disabled@example.test", INDIVIDUAL);
        assertThat(count("invoice_documents")).isEqualTo(1L); // auto-issue still queues; it just waits

        for (int i = 0; i < 4; i++) {
            makeDue();
            assertThat(worker.runOnce()).isZero();
        }
        Map<String, Object> row = doc(f.orderKey());
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(0);
        assertThat(row.get("error_class")).isEqualTo("PROVIDER_DISABLED");
        assertThat(row.get("last_error")).isEqualTo("Fatura sağlayıcısı yapılandırılmadı");
        assertThat(row.get("document_number")).isNull();
        assertThat(row.get("ettn")).isNull();
        assertThat(count("invoice_document_files")).isZero();
    }

    @Test
    void manualIssueRetryAndDownloadAreRefusedAndCustomersSeeNoButton() throws Exception {
        Fixture f = payOrder("inv-disabled-2@example.test", INDIVIDUAL);
        Cookie admin = staff("ADMIN");
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/issue", admin)).andExpect(status().isConflict());
        assertThat(count("invoice_documents")).isZero();
        mvc.perform(postEmpty("/api/v1/admin/invoices/" + f.orderKey() + "/retry", admin)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/admin/invoices/" + f.orderKey() + "/document").cookie(admin)).andExpect(status().isNotFound());

        JsonNode invoice = customerOrder(f).path("invoice");
        assertThat(invoice.path("status").asString()).isEqualTo("WAITING_PROVIDER");
        assertThat(invoice.path("documentAvailable").asBoolean()).isFalse();
        mvc.perform(get("/api/v1/account/orders/" + f.orderKey() + "/invoice/document").cookie(sessionCookie(f.session())))
            .andExpect(status().isNotFound());

        JsonNode overview = readJson(mvc.perform(get("/api/v1/admin/invoices").cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(overview.path("providerConfigured").asBoolean()).isFalse();
        assertThat(overview.path("issuanceEnabled").asBoolean()).isFalse();
    }

    @Test
    void anAlreadyIssuedDocumentIsHiddenFromCustomersWhileTheProviderIsDisabled() throws Exception {
        Fixture f = payOrder("inv-disabled-3@example.test", INDIVIDUAL);
        // A document issued earlier (e.g. while a provider was configured) with its stored PDF.
        long orderId = orderId(f.orderKey());
        long prep = jdbc.queryForObject("select id from invoice_preparations where order_id = ?", Long.class, orderId);
        long docId = jdbc.queryForObject("""
            insert into invoice_documents(order_id, preparation_id, idempotency_key, status, trigger_source,
                provider_document_id, document_number, issued_at)
            values (?, ?, ?, 'ISSUED', 'MANUAL', 'old-1', 'OLD-1', now()) returning id
            """, Long.class, orderId, prep, "b2c-inv:" + f.orderKey());
        assertThat(documents.storeFile(docId, new InvoiceGateway.DocumentFile(InvoiceGateway.DocumentFormat.PDF,
            FakeInvoiceGateway.placeholderPdf("OLD-1")))).isTrue();

        JsonNode invoice = customerOrder(f).path("invoice");
        assertThat(invoice.path("status").asString()).isEqualTo("ISSUED");
        assertThat(invoice.path("documentAvailable").asBoolean()).isFalse();
        mvc.perform(get("/api/v1/account/orders/" + f.orderKey() + "/invoice/document").cookie(sessionCookie(f.session())))
            .andExpect(status().isNotFound());
        // Staff can still read what was legally issued.
        mvc.perform(get("/api/v1/admin/invoices/" + f.orderKey() + "/document").cookie(staff("SUPPORT"))).andExpect(status().isOk());
    }

    /** The ISSUED sales invoice a provider created earlier; the disabled gateway can never issue one. */
    private void issuedSale(Fixture f) {
        long orderId = orderId(f.orderKey());
        long prep = jdbc.queryForObject("select id from invoice_preparations where order_id = ?", Long.class, orderId);
        jdbc.update("""
            insert into invoice_documents(order_id, preparation_id, idempotency_key, status, trigger_source,
                provider_document_id, document_number, issued_at)
            values (?, ?, ?, 'ISSUED', 'MANUAL', 'old-1', 'OLD-1', now())
            """, orderId, prep, "b2c-inv:" + f.orderKey());
    }

    @Test
    void creditAndCancellationDocumentsAreRefusedWhileTheProviderIsDisabled() throws Exception {
        String email = "inv-disabled-credit@example.test";
        Fixture f = payOrder(email, INDIVIDUAL, 2);
        issuedSale(f);
        var refund = refund(f, email, false, java.util.Map.of(1, "1"));
        jdbc.update("update commerce_orders set fulfilment_status = 'CANCELLED' where order_key = ?", f.orderKey());
        Cookie admin = staff("ADMIN");
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/refunds/" + refund.refundKey() + "/issue", admin))
            .andExpect(status().isConflict());
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/orders/" + f.orderKey() + "/cancellation/issue", admin))
            .andExpect(status().isConflict());
        mvc.perform(postEmpty("/api/v1/admin/credit-documents/icn_x/retry", admin)).andExpect(status().isConflict());
        assertThat(count("invoice_documents")).isEqualTo(1L); // only the old sales invoice

        JsonNode overview = readJson(mvc.perform(get("/api/v1/admin/credit-documents").cookie(admin)).andExpect(status().isOk()).andReturn());
        assertThat(overview.path("providerConfigured").asBoolean()).isFalse();
        assertThat(overview.path("issuanceEnabled").asBoolean()).isFalse();
        assertThat(overview.path("message").asString()).contains("bağlanmadı");
        assertThat(overview.path("items")).hasSize(2); // the refund and the cancelled order are listed but nothing is created
        assertThat(customerOrder(f).path("creditDocuments")).isEmpty();
    }

    @Test
    void autoQueuedCreditDocumentsWaitWithAReasonAndAreHiddenFromCustomers() throws Exception {
        invoiceProperties.setCreditAutoIssue(true);
        String email = "inv-disabled-credit-2@example.test";
        Fixture f = payOrder(email, INDIVIDUAL, 2);
        issuedSale(f);
        var refund = refund(f, email, false, java.util.Map.of(1, "1"));
        assertThat(count("invoice_documents")).isEqualTo(2L); // auto-issue still queues; it just waits
        for (int i = 0; i < 3; i++) {
            makeDue();
            assertThat(worker.runOnce()).isZero();
        }
        Map<String, Object> row = jdbc.queryForMap("select * from invoice_documents where kind = 'RETURN'");
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(0);
        assertThat(row.get("error_class")).isEqualTo("PROVIDER_DISABLED");
        assertThat(row.get("document_number")).isNull();
        assertThat(row.get("ettn")).isNull();
        assertThat(refund.status()).isEqualTo("SUCCEEDED");

        JsonNode credit = customerOrder(f).path("creditDocuments").get(0);
        assertThat(credit.path("status").asString()).isEqualTo("PREPARING");
        assertThat(credit.path("documentAvailable").asBoolean()).isFalse();
        mvc.perform(get("/api/v1/account/orders/" + f.orderKey() + "/credit-documents/" + row.get("document_key") + "/document")
            .cookie(sessionCookie(f.session()))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/admin/credit-documents/" + row.get("document_key") + "/document").cookie(staff("SUPPORT")))
            .andExpect(status().isConflict());
    }
}
