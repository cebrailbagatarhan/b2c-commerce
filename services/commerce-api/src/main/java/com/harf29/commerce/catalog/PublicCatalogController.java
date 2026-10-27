package com.harf29.commerce.catalog;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog")
public class PublicCatalogController {
    private static final int MAX_PAGE_SIZE = 60;
    private static final int MAX_SLUG_BATCH = 24;
    private static final java.util.regex.Pattern SLUG = java.util.regex.Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private final PublicCatalogService catalog;

    public PublicCatalogController(PublicCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/categories")
    public List<PublicCatalogCategory> categories() {
        return catalog.categories();
    }

    @GetMapping("/categories/{slug}/products")
    public ResponseEntity<PublicCatalogPage> categoryProducts(
        @PathVariable String slug,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "24") int size
    ) {
        if (!validPage(page, size)) {
            return ResponseEntity.badRequest().build();
        }
        if (catalog.category(slug).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(catalog.productsByCategory(slug, page, size));
    }

    @GetMapping("/products")
    public ResponseEntity<PublicCatalogPage> products(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "24") int size,
        @RequestParam(required = false) String slugs
    ) {
        if (slugs != null) {
            return slugBatch(slugs);
        }
        if (!validPage(page, size)) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(catalog.products(page, size));
    }

    @GetMapping("/sitemap")
    public ResponseEntity<PublicCatalogSitemap> sitemap() {
        return ResponseEntity.ok()
            .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofMinutes(5)).cachePublic())
            .body(catalog.sitemap());
    }

    @GetMapping("/products/{slug}")
    public ResponseEntity<PublicCatalogProduct> product(@PathVariable String slug) {
        return catalog.product(slug)
            .map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Fresh (uncached) lookup for client-side lists such as "recently viewed": only products that
     * are published and sellable right now come back, so stale browser data never resurrects them.
     */
    private ResponseEntity<PublicCatalogPage> slugBatch(String raw) {
        List<String> slugs = java.util.Arrays.stream(raw.split(","))
            .map(String::trim)
            .filter(value -> !value.isEmpty())
            .distinct()
            .limit(MAX_SLUG_BATCH)
            .toList();
        if (slugs.stream().anyMatch(value -> value.length() > 220 || !SLUG.matcher(value).matches())) {
            return ResponseEntity.badRequest().build();
        }
        List<PublicCatalogProductSummary> items = catalog.productsBySlugs(slugs);
        return ResponseEntity.ok()
            .cacheControl(org.springframework.http.CacheControl.noStore())
            .body(new PublicCatalogPage(items, 0, Math.max(1, slugs.size()), items.size(), items.isEmpty() ? 0 : 1));
    }

    private boolean validPage(int page, int size) {
        return page >= 0 && size > 0 && size <= MAX_PAGE_SIZE;
    }
}
