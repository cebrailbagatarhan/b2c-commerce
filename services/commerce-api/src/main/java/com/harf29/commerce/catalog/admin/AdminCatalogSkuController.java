package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.ExportPlan;
import com.harf29.commerce.catalog.admin.AdminCatalogSkuService.SkuPage;
import com.harf29.commerce.catalog.admin.SpreadsheetWriters.TableWriter;
import com.harf29.commerce.staff.StaffPrincipal;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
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
     * written, when it would exceed {@code catalog.export.max-skus}. Results above
     * {@code catalog.export.sync-max-skus} are refused with 409: use the background export job instead
     * ({@link AdminCatalogSkuExportJobController}), because a long streamed request can hit proxy timeouts.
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

        String name = SkuExportFormat.fileName(xlsx);
        response.setStatus(HttpStatus.OK.value());
        response.setContentType(SkuExportFormat.contentType(xlsx));
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Export-Rows", Long.toString(plan.rows()));

        try (TableWriter writer = SkuExportFormat.writer(response.getOutputStream(), xlsx)) {
            writer.header(SkuExportFormat.HEADERS);
            skus.stream(plan, row -> {
                try {
                    writer.row(SkuExportFormat.cells(row));
                } catch (IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            });
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }
}
