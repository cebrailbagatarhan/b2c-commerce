package com.harf29.commerce.storage;

import java.util.regex.Pattern;

/** Deterministic opaque keys; they carry only a kind and numeric ids, never names, order numbers or personal data. */
public final class PrivateDocumentKeys {
    public static final String INVOICE = "invoice";
    public static final String CARRIER_LABEL = "carrier-label";
    public static final String CATALOG_EXPORT = "catalog-export";

    private static final Pattern VALID =
        Pattern.compile("(invoice/\\d{1,18}/[A-Z]{2,8}|carrier-label/\\d{1,18}|catalog-export/\\d{1,18})");

    private PrivateDocumentKeys() {}

    public static String invoice(long documentId, String format) {
        return validate(INVOICE + "/" + documentId + "/" + format);
    }

    public static String carrierLabel(long carrierShipmentId) {
        return validate(CARRIER_LABEL + "/" + carrierShipmentId);
    }

    public static String catalogExport(long jobId) {
        return validate(CATALOG_EXPORT + "/" + jobId);
    }

    public static String validate(String key) {
        if (key == null || !VALID.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid private document key.");
        }
        return key;
    }
}
