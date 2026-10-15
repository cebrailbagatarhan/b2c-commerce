package com.harf29.commerce.marketing;

import com.harf29.commerce.pricing.PromotionEngine;
import com.harf29.commerce.pricing.PromotionRepository;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public, read-only "X al Y öde" badge data for a product detail page. Only rules that are active
 * right now are returned; there is no countdown or stock/scarcity information.
 */
@RestController
@RequestMapping("/api/v1/marketing/promotions")
public class PublicPromotionController {
    private final PromotionRepository promotions;

    public PublicPromotionController(PromotionRepository promotions) {
        this.promotions = promotions;
    }

    @GetMapping("/product/{slug}")
    public List<ProductBadge> product(@PathVariable String slug) {
        var facets = promotions.facetsForPublishedProduct(slug);
        if (facets.isEmpty()) return List.of();
        return promotions.findActiveByType(PromotionEngine.Type.BUY_X_PAY_Y).stream()
            .filter(rule -> matches(rule, slug, facets.get()))
            .map(rule -> new ProductBadge(
                rule.id(),
                rule.name(),
                rule.buyQuantity(),
                rule.payQuantity(),
                rule.buyQuantity() + " al " + rule.payQuantity() + " öde"
            ))
            .toList();
    }

    private boolean matches(PromotionEngine.Rule rule, String slug, PromotionRepository.Facets facets) {
        Set<String> keys = rule.targetKeys();
        return switch (rule.targetScope()) {
            case "PRODUCT" -> keys.contains(slug);
            case "BRAND" -> facets.brandSlug() != null && keys.contains(facets.brandSlug());
            case "CATEGORY" -> facets.categorySlugs().stream().anyMatch(keys::contains);
            default -> false;
        };
    }

    public record ProductBadge(long id, String name, int buyQuantity, int payQuantity, String label) {}
}
