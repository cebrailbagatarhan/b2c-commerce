package com.harf29.commerce.search;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CatalogSearchController {
    private static final Pattern ATTRIBUTE_CODE = Pattern.compile("[a-zA-Z0-9_-]{1,64}");

    private final CatalogSearchService search;

    public CatalogSearchController(CatalogSearchService search) {
        this.search = search;
    }

    @GetMapping("/api/v1/search")
    public ResponseEntity<CatalogSearchResponse> search(
        @RequestParam(defaultValue = "") String q,
        @RequestParam(required = false) List<String> category,
        @RequestParam(required = false) List<String> brand,
        @RequestParam(required = false) BigDecimal minPrice,
        @RequestParam(required = false) BigDecimal maxPrice,
        @RequestParam(required = false) List<String> attribute,
        @RequestParam(defaultValue = "relevance") String sort,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "24") int size
    ) {
        try {
            CatalogSearchQuery query = new CatalogSearchQuery(
                q,
                clean(category),
                clean(brand),
                minPrice,
                maxPrice,
                parseAttributes(attribute),
                parseSort(sort),
                page,
                size
            );
            return ResponseEntity.ok(search.search(query));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().build();
        }
    }

    @GetMapping("/api/v1/search/suggest")
    public ResponseEntity<List<String>> suggest(
        @RequestParam String q,
        @RequestParam(defaultValue = "5") int limit
    ) {
        if (q == null || q.isBlank() || q.length() > 120 || limit < 1 || limit > 10) {
            return ResponseEntity.badRequest().build();
        }
        return ResponseEntity.ok(search.suggest(q.trim(), limit));
    }

    private CatalogSearchSort parseSort(String value) {
        return switch (value) {
            case "relevance" -> CatalogSearchSort.RELEVANCE;
            case "price-asc" -> CatalogSearchSort.PRICE_ASC;
            case "price-desc" -> CatalogSearchSort.PRICE_DESC;
            case "newest" -> CatalogSearchSort.NEWEST;
            default -> throw new IllegalArgumentException("Unknown sort.");
        };
    }

    private List<String> clean(List<String> values) {
        if (values == null) return List.of();
        return values.stream()
            .filter(value -> value != null && !value.isBlank())
            .map(String::trim)
            .distinct()
            .limit(20)
            .toList();
    }

    private Map<String, List<String>> parseAttributes(List<String> values) {
        if (values == null) return Map.of();

        Map<String, List<String>> parsed = new LinkedHashMap<>();
        for (String raw : values) {
            if (raw == null || raw.isBlank()) continue;
            int separator = raw.indexOf(':');
            if (separator < 1 || separator == raw.length() - 1) {
                throw new IllegalArgumentException("Attribute filter must be code:value.");
            }
            String code = raw.substring(0, separator).trim();
            String value = raw.substring(separator + 1).trim();
            if (!ATTRIBUTE_CODE.matcher(code).matches() || value.isBlank() || value.length() > 120) {
                throw new IllegalArgumentException("Invalid attribute filter.");
            }
            parsed.computeIfAbsent(code, ignored -> new ArrayList<>()).add(value);
        }
        parsed.replaceAll((key, list) -> list.stream().distinct().limit(20).toList());
        return Map.copyOf(parsed);
    }
}
