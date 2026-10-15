package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.ExportPlan;
import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.SkuPage;
import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.SkuRow;
import com.harf29.commerce.catalog.admin.SpreadsheetWriters.NumberStyle;
import com.harf29.commerce.catalog.admin.SpreadsheetWriters.TableWriter;
import com.harf29.commerce.staff.StaffPrincipal;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** SKU-level catalog list, per-product SKU pages and the streamed full export (N24 K4). */
@RestController
@RequestMapping("/api/v1/admin/catalog")
public class AdminCatalogSkuController {
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

    static final List<String> HEADERS = List.of(
        "Ürün ID", "SKU ID", "Ürün adı", "Ürün adresi", "Marka", "Kategori", "Kaynak (ürün)", "Kaynak (SKU)",
        "SKU", "Barkod", "Varyant", "Birim", "Fiyat (TRY)", "KDV (%)", "Stok", "SKU durumu", "Ürün durumu",
        "Yayın durumu", "Kontroller", "Son güncelleme (İstanbul)");
    private static final double[] WIDTHS = {10, 10, 48, 36, 20, 24, 14, 14, 22, 20, 30, 8, 14, 9, 12, 12, 12, 14, 36, 20};
    /** Numeric columns by position (null = text); SKU (8) and barcode (9) are always text. */
    private static final List<NumberStyle> NUMBER_STYLES = Arrays.asList(
        NumberStyle.INTEGER, NumberStyle.INTEGER, null, null, null, null, null, null,
        null, null, null, null, NumberStyle.PRICE, NumberStyle.PRICE, NumberStyle.QUANTITY, null, null,
        null, null, null);

    private final AdminCatalogSkuService skus;

    public AdminCatalogSkuController(AdminCatalogSkuService skus) {
        this.skus = skus;
    }

    @GetMapping("/skus")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public SkuPage list(
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "ALL") String source,
        @RequestParam(defaultValue = "ALL") String publication,
        @RequestParam(defaultValue = "") String category,
        @RequestParam(defaultValue = "ALL") String quality,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size,
        @RequestParam(required = false) Long after
    ) {
        return skus.list(q, source, publication, category, quality, page, size, after);
    }

    @GetMapping("/products/{productId}/skus")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public SkuPage productSkus(
        @PathVariable long productId,
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size
    ) {
        return skus.productSkus(productId, q, page, size);
    }

    /**
     * Every SKU of the filtered catalog as CSV or XLSX. The file is generated and streamed here from one
     * database snapshot (never assembled in the browser) and is refused up front, before any byte is
     * written, when it would exceed {@code catalog.export.max-skus}.
     */
    @GetMapping("/skus/export")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public void export(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestParam(defaultValue = "xlsx") String format,
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "ALL") String source,
        @RequestParam(defaultValue = "ALL") String publication,
        @RequestParam(defaultValue = "") String category,
        @RequestParam(defaultValue = "ALL") String quality,
        HttpServletResponse response
    ) throws IOException {
        boolean xlsx = "xlsx".equals(format);
        if (!xlsx && !"csv".equals(format)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz dosya biçimi.");
        }
        ExportPlan plan = skus.planExport(principal.staffId(), format, q, source, publication, category, quality);

        String name = "29harf-sku-katalog-" + ZonedDateTime.now(ISTANBUL).format(FILE_STAMP) + (xlsx ? ".xlsx" : ".csv");
        response.setStatus(HttpStatus.OK.value());
        response.setContentType(xlsx
            ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            : "text/csv;charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Export-Rows", Long.toString(plan.rows()));

        try (TableWriter writer = xlsx
            ? SpreadsheetWriters.xlsx(response.getOutputStream(), "SKU listesi", WIDTHS, NUMBER_STYLES)
            : SpreadsheetWriters.csv(response.getOutputStream())) {
            writer.header(HEADERS);
            skus.stream(plan, row -> {
                try {
                    writer.row(cells(row));
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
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
            row.skuCode(), row.barcode(), variant, row.unit(),
            row.publicPrice(), row.vatRate(), row.stockQuantity(),
            row.active() ? "Aktif" : "Pasif", row.productActive() ? "Aktif" : "Pasif", publication(row.publicationStatus()),
            String.join("; ", checks),
            row.updatedAt() == null ? null : row.updatedAt().atZoneSameInstant(ISTANBUL).format(STAMP)
        );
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
