package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.CatalogExportJobService.Download;
import com.harf29.commerce.catalog.admin.CatalogExportJobService.Filters;
import com.harf29.commerce.catalog.admin.CatalogExportJobService.JobView;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Background SKU export: request, status polling and download. Roles: ADMIN, MANAGEMENT, CONTENT. */
@RestController
@RequestMapping("/api/v1/admin/catalog/skus")
@PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
public class AdminCatalogSkuExportJobController {
    private final CatalogExportJobService jobs;

    public AdminCatalogSkuExportJobController(CatalogExportJobService jobs) {
        this.jobs = jobs;
    }

    public record JobRequest(String format, String q, String source, String publication, String category, String quality) {}

    @PostMapping("/export-jobs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public JobView request(@AuthenticationPrincipal StaffPrincipal staff, @RequestBody JobRequest body) {
        return jobs.request(staff, body.format() == null ? "xlsx" : body.format(), new Filters(
            body.q() == null ? "" : body.q(), body.source() == null ? "ALL" : body.source(),
            body.publication() == null ? "ALL" : body.publication(), body.category() == null ? "" : body.category(),
            body.quality() == null ? "ALL" : body.quality()));
    }

    @GetMapping("/export-jobs")
    public List<JobView> recent(@AuthenticationPrincipal StaffPrincipal staff) {
        return jobs.recent(staff);
    }

    @GetMapping("/export-jobs/{id}")
    public JobView status(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable UUID id) {
        return jobs.get(staff, id);
    }

    @GetMapping("/export-jobs/{id}/download")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal StaffPrincipal staff, @PathVariable UUID id) {
        Download file = jobs.download(staff, id);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.parseMediaType(file.contentType()))
            .contentLength(file.content().length)
            .body(file.content());
    }
}
