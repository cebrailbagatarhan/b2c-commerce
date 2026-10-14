package com.harf29.commerce.catalog.admin;

import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * A barcode identifies one package content. This guard gives the admin a readable 409 before
 * the write; the V38 trigger remains the race-safe authority and the error advice maps it to the same 409.
 */
final class BarcodePackageGuard {
    static final String MESSAGE = "Bu barkod başka bir SKU'da farklı birim veya paket adediyle kayıtlı. "
        + "Aynı barkod iki farklı paket içeriğini temsil edemez; barkodu veya paket bilgisini düzeltin.";
    /** Text raised by the V38 trigger; the driver message does not always carry the constraint name. */
    static final String TRIGGER_TEXT = "barcode maps to a different package quantity";

    private BarcodePackageGuard() {}

    /** @param excludeSkuId SKU being edited, or 0 for a new SKU */
    static void check(JdbcTemplate jdbc, String barcode, SaleUnit unit, BigDecimal quantity, long excludeSkuId) {
        if (barcode == null || barcode.isBlank()) return;
        Long clash = jdbc.queryForObject("""
            select count(*) from catalog_skus
            where barcode = ? and id <> ? and (sale_unit <> ? or package_quantity <> ?)
            """, Long.class, barcode, excludeSkuId, unit.name(), quantity);
        if (clash != null && clash > 0) throw new ResponseStatusException(HttpStatus.CONFLICT, MESSAGE);
    }

    static boolean isBarcodeConflict(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            String message = cause.getMessage();
            if (message != null && message.contains(TRIGGER_TEXT)) return true;
        }
        return false;
    }

}
