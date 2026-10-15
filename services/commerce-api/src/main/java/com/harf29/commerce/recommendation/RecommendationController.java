package com.harf29.commerce.recommendation;

import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import com.harf29.commerce.recommendation.RecommendationService.AdminPair;
import com.harf29.commerce.recommendation.RecommendationService.Overview;
import com.harf29.commerce.recommendation.RecommendationService.RunSummary;
import com.harf29.commerce.staff.StaffPrincipal;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class RecommendationController {
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private final RecommendationService recommendations;

    public RecommendationController(RecommendationService recommendations) {
        this.recommendations = recommendations;
    }

    /** Fresh (uncached): hidden, unpublished or sold-out products must vanish at once. Empty when there is no data. */
    @GetMapping("/api/v1/catalog/products/{slug}/also-bought")
    public ResponseEntity<List<PublicCatalogProductSummary>> alsoBought(@PathVariable String slug) {
        if (slug.length() > 220 || !SLUG.matcher(slug).matches()) return ResponseEntity.badRequest().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(recommendations.shelf(slug));
    }

    @GetMapping("/api/v1/admin/recommendations")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public Overview overview() {
        return recommendations.overview();
    }

    @PutMapping("/api/v1/admin/recommendations/settings")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public Overview settings(@AuthenticationPrincipal StaffPrincipal principal, @RequestBody SettingsRequest request) {
        if (request == null || request.shelfEnabled() == null) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "shelfEnabled gerekli.");
        }
        return recommendations.setShelfEnabled(principal.staffId(), request.shelfEnabled());
    }

    @PostMapping("/api/v1/admin/recommendations/recompute")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public RunSummary recompute(@AuthenticationPrincipal StaffPrincipal principal) {
        return recommendations.recompute(principal.staffId(), "MANUAL");
    }

    @GetMapping("/api/v1/admin/recommendations/pairs")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public List<AdminPair> pairs(
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "100") int limit
    ) {
        return recommendations.pairs(q != null && q.length() > 120 ? q.substring(0, 120) : q, limit);
    }

    @PutMapping("/api/v1/admin/recommendations/pairs/{productId}/{relatedProductId}")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public Map<String, Boolean> hidePair(
        @AuthenticationPrincipal StaffPrincipal principal,
        @PathVariable long productId,
        @PathVariable long relatedProductId,
        @RequestBody HidePairRequest request
    ) {
        if (request == null || request.hidden() == null) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "hidden gerekli.");
        }
        recommendations.setPairHidden(principal.staffId(), productId, relatedProductId, request.hidden());
        return Map.of("hidden", request.hidden());
    }

    public record SettingsRequest(Boolean shelfEnabled) {}
    public record HidePairRequest(Boolean hidden) {}

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> failed(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
            .body(Map.of("error", error.getReason() == null ? "İşlem yapılamadı." : error.getReason()));
    }
}
