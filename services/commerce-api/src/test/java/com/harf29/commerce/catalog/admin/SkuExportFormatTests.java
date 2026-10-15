package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.SkuRow;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class SkuExportFormatTests {
    private static SkuRow row(String saleUnit, String packageQuantity) {
        return new SkuRow(7, 3, "Ürün", "urun", "MANUAL", "MANUAL", "PUBLISHED", true, "Marka", "Kategori",
            "SKU-1", "8690000000017", "default", "AD",
            saleUnit, packageQuantity == null ? null : new BigDecimal(packageQuantity),
            new BigDecimal("10.00"), new BigDecimal("20.00"), new BigDecimal("5.000"),
            true, OffsetDateTime.parse("2026-10-15T09:00:00Z"), null, false, false, false);
    }

    @Test
    void headersAndCellsStayAlignedAndLabelTheErpUnitSeparately() {
        List<Object> cells = SkuExportFormat.cells(row("KUTU", "12.000"));
        assertThat(cells).hasSameSizeAs(SkuExportFormat.HEADERS);
        int erp = SkuExportFormat.HEADERS.indexOf("Birim (ERP)");
        int sale = SkuExportFormat.HEADERS.indexOf("Satış birimi");
        int pack = SkuExportFormat.HEADERS.indexOf("Paket adedi");
        assertThat(erp).isGreaterThanOrEqualTo(0);
        assertThat(sale).isEqualTo(erp + 1);
        assertThat(pack).isEqualTo(erp + 2);
        assertThat(SkuExportFormat.HEADERS).doesNotContain("Birim");
        assertThat(cells.get(erp)).isEqualTo("AD");
        assertThat(cells.get(sale)).isEqualTo("Kutu");
        assertThat(cells.get(pack)).isEqualTo(new BigDecimal("12.000"));
        assertThat(cells.get(SkuExportFormat.HEADERS.indexOf("Fiyat (TRY)"))).isEqualTo(new BigDecimal("10.00"));
        assertThat(cells.get(SkuExportFormat.HEADERS.indexOf("Stok"))).isEqualTo(new BigDecimal("5.000"));
    }

    @Test
    void unknownOrMissingSaleUnitDoesNotBreakTheRow() {
        assertThat(SkuExportFormat.cells(row(null, null))).hasSameSizeAs(SkuExportFormat.HEADERS);
        assertThat(SkuExportFormat.cells(row("KG", "1.000")).get(SkuExportFormat.HEADERS.indexOf("Satış birimi")))
            .isEqualTo("Kilogram");
    }
}
