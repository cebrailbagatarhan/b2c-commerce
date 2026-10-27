package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.SkuRow;
import com.harf29.commerce.catalog.admin.SpreadsheetWriters.NumberStyle;
import com.harf29.commerce.catalog.admin.SpreadsheetWriters.TableWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Columns, cell formatting and file naming shared by the synchronous and the background SKU export. */
final class SkuExportFormat {
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");
    static final String XLSX_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    static final String CSV_TYPE = "text/csv;charset=UTF-8";

    private SkuExportFormat() {}

    static final List<String> HEADERS = List.of(
        "Ürün ID", "SKU ID", "Ürün adı", "Ürün adresi", "Marka", "Kategori", "Kaynak (ürün)", "Kaynak (SKU)",
        "SKU", "Barkod", "Varyant", "Birim (ERP)", "Satış birimi", "Paket adedi", "Fiyat (TRY)", "KDV (%)", "Stok", "SKU durumu", "Ürün durumu",
        "Yayın durumu", "Kontroller", "Son güncelleme (İstanbul)");
    private static final double[] WIDTHS = {10, 10, 48, 36, 20, 24, 14, 14, 22, 20, 30, 10, 14, 12, 14, 9, 12, 12, 12, 14, 36, 20};
    /** Numeric columns by position (null = text); SKU (8) and barcode (9) are always text. */
    private static final List<NumberStyle> NUMBER_STYLES = Arrays.asList(
        NumberStyle.INTEGER, NumberStyle.INTEGER, null, null, null, null, null, null,
        null, null, null, null, null, NumberStyle.QUANTITY, NumberStyle.PRICE, NumberStyle.PRICE, NumberStyle.QUANTITY, null, null,
        null, null, null);


    static TableWriter writer(OutputStream out, boolean xlsx) throws IOException {
        return xlsx ? SpreadsheetWriters.xlsx(out, "SKU listesi", WIDTHS, NUMBER_STYLES) : SpreadsheetWriters.csv(out);
    }

    static String contentType(boolean xlsx) {
        return xlsx ? XLSX_TYPE : CSV_TYPE;
    }

    static String fileName(boolean xlsx) {
        return "29harf-sku-katalog-" + ZonedDateTime.now(ISTANBUL).format(FILE_STAMP) + (xlsx ? ".xlsx" : ".csv");
    }

    static List<Object> cells(SkuRow row) {
        List<String> checks = new ArrayList<>();
        if (row.missingBarcode()) checks.add("Barkod eksik");
        if (row.duplicateBarcode()) checks.add("Tekrarlanan barkod");
        if (row.noStock()) checks.add("Stok yok");
        String variant = row.options() != null ? row.options()
            : "default".equals(row.variantKey()) ? null : row.variantKey();
        return Arrays.asList(
            row.productId(), row.skuId(), row.productName(), row.productSlug(), row.brandName(), row.categoryName(),
            source(row.productSource()), source(row.skuSource()),
            row.skuCode(), row.barcode(), variant, row.unit(), saleUnit(row.saleUnit()), row.packageQuantity(),
            row.publicPrice(), row.vatRate(), row.stockQuantity(),
            row.active() ? "Aktif" : "Pasif", row.productActive() ? "Aktif" : "Pasif", publication(row.publicationStatus()),
            String.join("; ", checks),
            row.updatedAt() == null ? null : row.updatedAt().atZoneSameInstant(ISTANBUL).format(STAMP)
        );
    }

    private static String saleUnit(String code) {
        return switch (code == null ? "" : code) {
            case "ADET" -> "Adet";
            case "KUTU" -> "Kutu";
            case "PAKET" -> "Paket";
            case "KOLI" -> "Koli";
            case "GRAM" -> "Gram";
            case "KG" -> "Kilogram";
            case "LITRE" -> "Litre";
            case "METRE" -> "Metre";
            default -> code;
        };
    }

    private static String source(String kind) {
        return "ERP".equals(kind) ? "Netsis" : "Manuel";
    }

    private static String publication(String status) {
        return switch (status == null ? "" : status) {
            case "PUBLISHED" -> "Yayında";
            case "DRAFT" -> "Taslak";
            case "ARCHIVED" -> "Arşiv";
            default -> status;
        };
    }
}
