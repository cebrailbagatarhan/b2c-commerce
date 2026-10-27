package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/catalog")
public class AdminCatalogController {
    private final AdminCatalogService catalog;

    public AdminCatalogController(AdminCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/products")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminCatalogService.ProductRow> products(
        @RequestParam(defaultValue = "250") int limit
    ) {
        return catalog.products(limit);
    }

    @GetMapping("/products/search")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public AdminCatalogService.ProductPage search(
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "ALL") String source,
        @RequestParam(defaultValue = "ALL") String publication,
        @RequestParam(defaultValue = "") String category,
        @RequestParam(defaultValue = "ALL") String quality,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "25") int size
    ) {
        return catalog.search(q, source, publication, category, quality, page, size);
    }

    @GetMapping("/products/export")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public AdminCatalogService.ProductPage export(
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "ALL") String source,
        @RequestParam(defaultValue = "ALL") String publication,
        @RequestParam(defaultValue = "") String category,
        @RequestParam(defaultValue = "ALL") String quality
    ) {
        return catalog.export(q, source, publication, category, quality);
    }

    @GetMapping("/products/{productId}/codes")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminCatalogService.ProductCode> codes(@PathVariable long productId) {
        return catalog.codes(productId);
    }

    @GetMapping("/brands")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminCatalogService.BrandRow> brands(
        @RequestParam(defaultValue = "") String q,
        @RequestParam(defaultValue = "20") int limit
    ) {
        return catalog.brands(q, limit);
    }

    @GetMapping("/categories")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminCatalogService.CategoryRow> categories() {
        return catalog.categories();
    }

    @PostMapping("/products")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public AdminCatalogService.ProductRow create(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody AdminCatalogService.ProductInput input
    ) {
        return catalog.create(principal.staffId(), input);
    }

    @PatchMapping("/products/{productId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public AdminCatalogService.ProductRow update(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long productId,
        @RequestBody AdminCatalogService.ProductPatch patch
    ) {
        return catalog.update(principal.staffId(), productId, patch);
    }
}
