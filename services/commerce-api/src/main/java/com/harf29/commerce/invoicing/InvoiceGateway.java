package com.harf29.commerce.invoicing;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * Port for issuing a legal e-fatura / e-arşiv document. It is provider-agnostic on purpose: whether
 * Logo Netsis or a separate e-document integrator issues the document is still undecided
 * (DIS_BAGIMLILIK), and no real endpoint, GİB document schema, scenario, series/prefix or credential
 * is encoded here. Until a real adapter exists {@link DisabledInvoiceGateway} is the default.
 *
 * <p>Contract for implementations:
 * <ul>
 *   <li>{@link #issue} MUST be idempotent on the idempotency key: a repeated call with the same key
 *       returns the existing document and never creates a second legal document.</li>
 *   <li>{@link #queryByIdempotencyKey} MUST report an existing document so a caller can recover
 *       from a timeout without re-sending.</li>
 *   <li>Implementations never write to the ERP database directly and never log the payload.</li>
 * </ul>
 */
public interface InvoiceGateway {
    String providerId();

    /** false means no provider is configured; the worker leaves jobs untouched and manual issue is refused. */
    boolean enabled();

    /**
     * Issues the sale document from the immutable order snapshot.
     *
     * @throws InvoiceTransientException the provider was reachable but could not take the request now (nothing was created)
     * @throws InvoiceTimeoutException the outcome is unknown; the document may exist
     * @throws InvoiceRejectedException the provider refused the document; retrying unchanged will not help
     */
    IssueResult issue(InvoicePayload payload, String idempotencyKey);

    /** Looks up a document by idempotency key; empty when the provider has none. */
    Optional<IssueResult> queryByIdempotencyKey(String idempotencyKey);

    /** Placeholder: cancellation (iptal) of an issued document. Not used by any flow yet. */
    CancelResult cancel(String providerDocumentId, String reason, String idempotencyKey);

    /** Placeholder: return / credit document (iade faturası) referring to an issued sale. Not used by any flow yet. */
    IssueResult issueReturn(InvoicePayload payload, String originalProviderDocumentId, String idempotencyKey);

    /** Fetches the issued document bytes for secure download. */
    DocumentFile fetchDocument(String providerDocumentId, DocumentFormat format);

    enum DocumentFormat {
        PDF("application/pdf", "pdf"), XML("application/xml", "xml");

        private final String contentType;
        private final String extension;

        DocumentFormat(String contentType, String extension) {
            this.contentType = contentType;
            this.extension = extension;
        }

        public String contentType() { return contentType; }
        public String extension() { return extension; }
    }

    enum ProviderStatus { ISSUED, PROCESSING, REJECTED }

    /** {@code ettn} is the document UUID; {@code rejectionCode} is set only for REJECTED. */
    record IssueResult(
        String providerDocumentId, String documentNumber, UUID ettn, ProviderStatus status, String rejectionCode
    ) {}

    record CancelResult(String status) {}

    record DocumentFile(DocumentFormat format, byte[] content) {}

    /** Immutable-snapshot view of a paid order; amounts are BigDecimal, never live catalog data. */
    record InvoicePayload(
        String idempotencyKey,
        String orderKey,
        String currency,
        OffsetDateTime paidAt,
        String shippingMethod,
        String couponCode,
        BigDecimal merchandiseGross,
        BigDecimal discount,
        BigDecimal shippingGross,
        BigDecimal netTotal,
        BigDecimal vatTotal,
        BigDecimal grandTotal,
        JsonNode shippingAddress,
        JsonNode billingAddress,
        JsonNode billingProfile,
        List<Line> lines
    ) {}

    record Line(
        int lineNo,
        String skuCode,
        String productName,
        BigDecimal quantity,
        BigDecimal unitGross,
        BigDecimal vatRate,
        BigDecimal originalGross,
        BigDecimal discount,
        BigDecimal net,
        BigDecimal vat,
        BigDecimal gross,
        String saleUnit,
        BigDecimal packageQuantity
    ) {}

    /** Error codes are short provider-neutral identifiers ([A-Za-z0-9_.-]); never raw provider text. */
    class InvoiceTransientException extends RuntimeException {
        private final String code;
        public InvoiceTransientException(String code) { super(code); this.code = code; }
        public String code() { return code; }
    }

    class InvoiceTimeoutException extends RuntimeException {
        private final String code;
        public InvoiceTimeoutException(String code) { super(code); this.code = code; }
        public String code() { return code; }
    }

    class InvoiceRejectedException extends RuntimeException {
        private final String code;
        public InvoiceRejectedException(String code) { super(code); this.code = code; }
        public String code() { return code; }
    }
}
