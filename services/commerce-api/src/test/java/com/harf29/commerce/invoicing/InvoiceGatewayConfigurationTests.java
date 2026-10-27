package com.harf29.commerce.invoicing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class InvoiceGatewayConfigurationTests {
    @Configuration
    @EnableConfigurationProperties(InvoiceProperties.class)
    static class Support {}

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner().withUserConfiguration(Support.class, InvoiceGatewayConfiguration.class);
    }

    @Test
    void defaultIsDisabledAndRefusesEveryOperation() {
        runner().run(context -> {
            InvoiceGateway gateway = context.getBean(InvoiceGateway.class);
            assertThat(gateway).isInstanceOf(DisabledInvoiceGateway.class);
            assertThat(gateway.enabled()).isFalse();
            String message = "Fatura sağlayıcısı yapılandırılmadı";
            assertThatThrownBy(() -> gateway.issue(null, "k")).hasMessage(message);
            assertThatThrownBy(() -> gateway.queryByIdempotencyKey("k")).hasMessage(message);
            assertThatThrownBy(() -> gateway.cancel("d", "r", "k")).hasMessage(message);
            assertThatThrownBy(() -> gateway.issueReturn(null, "d", "k")).hasMessage(message);
            assertThatThrownBy(() -> gateway.fetchDocument("d", InvoiceGateway.DocumentFormat.PDF)).hasMessage(message);
        });
    }

    @Test
    void fakeProviderNeedsPreviewModeAndNoProductionProfile() {
        runner().withPropertyValues("invoicing.provider=fake")
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues("invoicing.provider=fake", "account.preview-mode=true", "spring.profiles.active=prod")
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues("invoicing.provider=fake", "account.preview-mode=true", "spring.profiles.active=production")
            .run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues("invoicing.provider=fake", "account.preview-mode=true")
            .run(context -> assertThat(context.getBean(InvoiceGateway.class)).isInstanceOf(FakeInvoiceGateway.class));
    }

    @Test
    void unknownProviderFailsStartup() {
        runner().withPropertyValues("invoicing.provider=gib")
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void fakeDocumentsAreObviouslyFake() {
        FakeInvoiceGateway fake = new FakeInvoiceGateway();
        var result = fake.issue(null, "b2c-inv:ord_x");
        assertThat(result.documentNumber()).startsWith("DEMO");
        assertThat(result.ettn()).isNotNull();
        assertThat(fake.issue(null, "b2c-inv:ord_x")).isEqualTo(result); // idempotent on the key
        assertThat(fake.documentCount()).isEqualTo(1);

        byte[] pdf = fake.fetchDocument(result.providerDocumentId(), InvoiceGateway.DocumentFormat.PDF).content();
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertThat(text).startsWith("%PDF-1.4").endsWith("%%EOF\n").contains("startxref").contains("DEMO000000001");
        assertThat(text).contains("<FEFF"); // exact notice stored as the UTF-16 title
        StringBuilder title = new StringBuilder();
        for (byte b : FakeInvoiceGateway.NOT_VALID_NOTICE.getBytes(StandardCharsets.UTF_16BE)) title.append(String.format("%02X", b));
        assertThat(text).contains(title);
        assertThat(FakeInvoiceGateway.NOT_VALID_NOTICE).isEqualTo("ÖRNEK — GEÇERSİZ BELGE");
        assertThat(pdf.length).isLessThan(2000);

        String xml = new String(fake.fetchDocument(result.providerDocumentId(), InvoiceGateway.DocumentFormat.XML).content(), StandardCharsets.UTF_8);
        assertThat(xml).contains("gecerli=\"false\"").doesNotContain("Invoice xmlns");
        // Credit documents can only refer to a sales document this provider issued.
        assertThatThrownBy(() -> fake.cancel("unknown", "r", "k")).isInstanceOf(InvoiceGateway.InvoiceRejectedException.class);
        assertThatThrownBy(() -> fake.issueReturn(null, "unknown", "k")).isInstanceOf(InvoiceGateway.InvoiceRejectedException.class);
        var credit = fake.issueReturn(null, result.providerDocumentId(), "b2c-inv-ret:rf_x");
        assertThat(credit.documentNumber()).isEqualTo("DEMO000000002");
        assertThat(fake.issueReturn(null, result.providerDocumentId(), "b2c-inv-ret:rf_x")).isEqualTo(credit);
        String creditPdf = new String(fake.fetchDocument(credit.providerDocumentId(), InvoiceGateway.DocumentFormat.PDF).content(),
            StandardCharsets.ISO_8859_1);
        assertThat(creditPdf).contains("credit note").contains("Ref: DEMO000000001").contains("<FEFF");
        String creditXml = new String(fake.fetchDocument(credit.providerDocumentId(), InvoiceGateway.DocumentFormat.XML).content(),
            StandardCharsets.UTF_8);
        assertThat(creditXml).contains("gecerli=\"false\"").contains("tur=\"RETURN\"").contains("referans=\"DEMO000000001\"");
    }

    @Test
    void errorCodesAreSanitizedBeforeTheyAreStored() {
        assertThat(InvoiceDocumentService.sanitizeCode("ali veli@example.com 123")).isEqualTo("ali_veli_example.com_123");
        assertThat(InvoiceDocumentService.sanitizeCode(null)).isEqualTo("unknown");
        assertThat(InvoiceDocumentService.sanitizeCode("x".repeat(200))).hasSize(64);
    }
}
