package com.harf29.commerce.invoicing;

import java.util.Optional;

/** Default gateway: never fakes success. Jobs wait (PENDING) until a real adapter is configured. */
public class DisabledInvoiceGateway implements InvoiceGateway {
    public static final String ID = "disabled";
    public static final String MESSAGE = "Fatura sağlayıcısı yapılandırılmadı";

    @Override public String providerId() { return ID; }

    @Override public boolean enabled() { return false; }

    @Override
    public IssueResult issue(InvoicePayload payload, String idempotencyKey) {
        throw new IllegalStateException(MESSAGE);
    }

    @Override
    public Optional<IssueResult> queryByIdempotencyKey(String idempotencyKey) {
        throw new IllegalStateException(MESSAGE);
    }

    @Override
    public IssueResult cancel(String originalProviderDocumentId, String reason, String idempotencyKey) {
        throw new IllegalStateException(MESSAGE);
    }

    @Override
    public IssueResult issueReturn(InvoicePayload payload, String originalProviderDocumentId, String idempotencyKey) {
        throw new IllegalStateException(MESSAGE);
    }

    @Override
    public DocumentFile fetchDocument(String providerDocumentId, DocumentFormat format) {
        throw new IllegalStateException(MESSAGE);
    }
}
