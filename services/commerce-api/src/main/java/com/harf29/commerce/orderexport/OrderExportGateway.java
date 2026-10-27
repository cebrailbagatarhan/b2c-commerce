package com.harf29.commerce.orderexport;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/**
 * Port to the ERP (Logo Netsis) for exporting a paid order. The real adapter is still open
 * (DIS_BAGIMLILIK): endpoint, auth, firm/branch/warehouse, document type and customer mapping
 * must come from the company. Until then {@link DisabledOrderExportGateway} is the default.
 *
 * <p>Contract for implementations: {@link #export} MUST be idempotent on
 * {@link OrderExportPayload#externalKey()} (a repeated call with the same key returns the
 * existing document reference and never creates a second document), and {@link #findByExternalKey}
 * MUST report an existing document so a caller can recover from a timeout without re-sending.
 * Implementations must never write to the ERP database directly.
 */
public interface OrderExportGateway {
    String providerId();

    /** false means no ERP connection is configured; the worker leaves jobs untouched. */
    boolean enabled();

    /**
     * Exports the order snapshot.
     *
     * @throws TransientExportException the ERP was reachable but could not take the order now
     * @throws ExportTimeoutException the outcome is unknown; the document may exist
     * @throws PermanentExportException the ERP rejected the order; retrying will not help
     */
    ExportReceipt export(OrderExportPayload payload);

    /** Looks up a document by external key; empty when the ERP has none. */
    Optional<ExportReceipt> findByExternalKey(String externalKey);

    record ExportReceipt(String documentRef) {}

    /** Immutable-snapshot view of a paid order; amounts are BigDecimal, never live catalog data. */
    record OrderExportPayload(
        String externalKey,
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
        /** Order-time snapshot; null for orders created before V42. */
        String saleUnit,
        BigDecimal packageQuantity
    ) {}

    class TransientExportException extends RuntimeException {
        public TransientExportException(String message) { super(message); }
    }

    class ExportTimeoutException extends RuntimeException {
        public ExportTimeoutException(String message) { super(message); }
    }

    class PermanentExportException extends RuntimeException {
        public PermanentExportException(String message) { super(message); }
    }
}
