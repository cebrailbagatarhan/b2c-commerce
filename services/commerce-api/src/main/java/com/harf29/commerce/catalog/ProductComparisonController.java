package com.harf29.commerce.catalog;

import java.util.List;
import java.util.HashSet;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/catalog/compare")
public class ProductComparisonController {
    private final PublicCatalogRepository catalog;
    private final JdbcTemplate jdbc;
    public ProductComparisonController(PublicCatalogRepository catalog, JdbcTemplate jdbc) {
        this.catalog = catalog; this.jdbc = jdbc;
    }

    @GetMapping
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public ResponseEntity<List<ComparisonItem>> compare(@RequestParam List<String> slug) {
        if (slug.size() < 2 || slug.size() > 4 || new HashSet<>(slug).size() != slug.size()
            || slug.stream().anyMatch(s -> s.length() > 220 || !s.matches("[a-z0-9]+(?:-[a-z0-9]+)*"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Aynı kategoriden 2–4 farklı ürün seçin.");
        }
        List<ComparisonItem> items = slug.stream().map(key -> {
            // Read the authoritative projection, not a cached price or client-supplied snapshot.
            PublicCatalogProduct product = catalog.findBySlug(key).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Seçilen ürünlerden biri artık yayında değil."));
            List<Attribute> attributes = jdbc.query("""
                select a.code, a.name, v.value_text from catalog_product_attribute_values v
                join catalog_attributes a on a.id = v.attribute_id
                join catalog_products p on p.id = v.product_id
                where p.slug = ? order by a.sort_order, a.id
                """, (rs, row) -> new Attribute(rs.getString("code"), rs.getString("name"), rs.getString("value_text")), key);
            return new ComparisonItem(product, attributes);
        }).toList();
        String category = items.getFirst().product().primaryCategorySlug();
        if (category == null || items.stream().anyMatch(i -> !category.equals(i.product().primaryCategorySlug()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Karşılaştırma için aynı kategoriden ürünler seçin.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(items);
    }

    public record ComparisonItem(PublicCatalogProduct product, List<Attribute> attributes) {}
    public record Attribute(String code, String name, String value) {}
}
