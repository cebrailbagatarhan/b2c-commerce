package com.harf29.commerce.catalog.links;

import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import com.harf29.commerce.catalog.links.ProductLinkService.AdminLink;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ProductLinkController {
    private static final java.util.regex.Pattern SLUG = java.util.regex.Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private final ProductLinkService links;

    public ProductLinkController(ProductLinkService links) {
        this.links = links;
    }

    @GetMapping("/api/v1/admin/catalog/products/{productId}/complementary")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminLink> adminList(@PathVariable long productId) {
        return links.list(productId);
    }

    @PutMapping("/api/v1/admin/catalog/products/{productId}/complementary")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public List<AdminLink> adminReplace(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long productId,
        @RequestBody ReplaceRequest request
    ) {
        return links.replace(principal.staffId(), productId, request.productIds());
    }

    /** Fresh (uncached): unpublished or hidden linked products must disappear immediately. */
    @GetMapping("/api/v1/catalog/products/{slug}/complementary")
    public ResponseEntity<List<PublicCatalogProductSummary>> publicRail(@PathVariable String slug) {
        if (slug.length() > 220 || !SLUG.matcher(slug).matches()) return ResponseEntity.badRequest().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(links.publicRail(slug));
    }

    public record ReplaceRequest(List<Long> productIds) {}

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> failed(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
            .body(Map.of("error", error.getReason() == null ? "İşlem yapılamadı." : error.getReason()));
    }
}
