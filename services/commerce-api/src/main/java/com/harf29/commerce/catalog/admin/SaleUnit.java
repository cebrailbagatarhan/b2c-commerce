package com.harf29.commerce.catalog.admin;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * Closed set of sale units for manually managed SKUs. Package units carry a package
 * quantity (KUTU with 12 means "12'li kutu"); every other unit always has quantity 1.
 * The ERP free-text {@code unit} column is never reinterpreted here.
 */
public enum SaleUnit {
    ADET(false), KUTU(true), PAKET(true), KOLI(true), GRAM(false), KG(false), LITRE(false), METRE(false);

    private static final BigDecimal MAX_PACKAGE = new BigDecimal("99999999999.999");
    private final boolean packaged;

    SaleUnit(boolean packaged) { this.packaged = packaged; }

    public boolean packaged() { return packaged; }

    public static SaleUnit parse(String value) {
        if (value == null || value.isBlank()) throw bad("Satış birimi zorunludur.");
        try { return valueOf(value.trim().toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException error) {
            throw bad("Geçersiz satış birimi. Geçerli değerler: ADET, KUTU, PAKET, KOLI, GRAM, KG, LITRE, METRE.");
        }
    }

    /** Validates the package quantity for this unit and returns it with scale 3. */
    public BigDecimal packageQuantity(BigDecimal value) {
        BigDecimal quantity = value == null ? BigDecimal.ONE : value;
        if (quantity.signum() <= 0 || quantity.compareTo(MAX_PACKAGE) > 0)
            throw bad("Paket adedi sıfırdan büyük ve izin verilen aralıkta olmalı.");
        BigDecimal scaled;
        try { scaled = quantity.setScale(3, RoundingMode.UNNECESSARY); }
        catch (ArithmeticException error) { throw bad("Paket adedi en fazla 3 ondalık basamak içerebilir."); }
        if (!packaged && scaled.compareTo(BigDecimal.ONE) != 0)
            throw bad(name() + " biriminde paket adedi 1 olmalı. Çoklu içerik için KUTU, PAKET veya KOLI seçin.");
        return scaled;
    }

    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }
}
