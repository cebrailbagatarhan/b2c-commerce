package com.harf29.commerce.catalog.sync;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;

final class CatalogSnapshotChecksum {
    private CatalogSnapshotChecksum() {}

    static String product(CatalogProductSnapshot snapshot) {
        return sha256(
            snapshot.erpProductId(),
            snapshot.name(),
            snapshot.brand() == null ? null : snapshot.brand().externalId(),
            snapshot.brand() == null ? null : snapshot.brand().name(),
            Boolean.toString(snapshot.active())
        );
    }

    static String sku(CatalogSkuSnapshot snapshot) {
        String[] values = {
            snapshot.erpSkuId(),
            snapshot.skuCode(),
            snapshot.variantKey(),
            snapshot.barcode(),
            snapshot.unit(),
            snapshot.currency(),
            decimal(snapshot.vatRate()),
            decimal(snapshot.publicPrice()),
            decimal(snapshot.compareAtPrice()),
            decimal(snapshot.stockQuantity()),
            Boolean.toString(snapshot.active())
        };
        // A negative ERP stock (stored as 0) must still register as a change; absent otherwise,
        // so existing checksums stay valid.
        if (snapshot.reportedNegativeStock() != null) {
            values = java.util.Arrays.copyOf(values, values.length + 1);
            values[values.length - 1] = "negative:" + decimal(snapshot.reportedNegativeStock());
        }
        return sha256(values);
    }

    static String slug(String name, String externalId) {
        String base = Normalizer.normalize(name.toLowerCase(Locale.forLanguageTag("tr")), Normalizer.Form.NFD)
            .replace("ı", "i")
            .replace("ş", "s")
            .replace("ğ", "g")
            .replace("ü", "u")
            .replace("ö", "o")
            .replace("ç", "c")
            .replaceAll("\\p{M}", "")
            .replaceAll("[^a-z0-9]+", "-")
            .replaceAll("(^-|-$)", "");

        if (base.isBlank()) {
            base = "urun";
        }
        return base + "-" + sha256(externalId).substring(0, 12);
    }

    private static String decimal(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private static String sha256(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                String normalized = value == null ? "<null>" : value;
                digest.update(normalized.getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0x1f);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", exception);
        }
    }
}
