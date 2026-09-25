package com.harf29.commerce.catalog;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog/products")
public class PublicCatalogController {
    private final PublicCatalogRepository catalog;

    public PublicCatalogController(PublicCatalogRepository catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/{slug}")
    public ResponseEntity<PublicCatalogProduct> product(@PathVariable String slug) {
        return catalog.findBySlug(slug)
            .map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
