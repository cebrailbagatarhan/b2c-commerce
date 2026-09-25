package com.harf29.commerce.search;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ElasticsearchCatalogSearchEngine implements CatalogSearchEngine {
    private final ElasticsearchHttpClient elastic;

    public ElasticsearchCatalogSearchEngine(ElasticsearchHttpClient elastic) {
        this.elastic = elastic;
    }

    @Override
    public CatalogSearchEngineResult search(CatalogSearchQuery query) {
        List<Object> filters = new ArrayList<>();

        if (!query.categories().isEmpty()) {
            filters.add(Map.of("terms", Map.of("categorySlugs", query.categories())));
        }
        if (!query.brands().isEmpty()) {
            filters.add(Map.of("terms", Map.of("brandSlug", query.brands())));
        }
        if (query.minPrice() != null || query.maxPrice() != null) {
            Map<String, Object> bounds = new java.util.LinkedHashMap<>();
            if (query.minPrice() != null) bounds.put("gte", query.minPrice());
            if (query.maxPrice() != null) bounds.put("lte", query.maxPrice());
            filters.add(Map.of("range", Map.of("minPrice", bounds)));
        }
        query.attributes().forEach((code, values) -> {
            if (!values.isEmpty()) {
                filters.add(Map.of("terms", Map.of("attributes." + code, values)));
            }
        });

        Object textQuery;
        if (query.query().isBlank()) {
            textQuery = Map.of("match_all", Map.of());
        } else {
            textQuery = Map.of("bool", Map.of(
                "should", List.of(
                    Map.of("term", Map.of("skuCodes", Map.of("value", query.query(), "boost", 20))),
                    Map.of("term", Map.of("barcodes", Map.of("value", query.query(), "boost", 30))),
                    Map.of("multi_match", Map.of(
                        "query", query.query(),
                        "fields", List.of("name^6", "brandName^3", "description"),
                        "type", "best_fields",
                        "fuzziness", "AUTO",
                        "prefix_length", 1
                    ))
                ),
                "minimum_should_match", 1
            ));
        }

        Map<String, Object> bool = new java.util.LinkedHashMap<>();
        bool.put("must", List.of(textQuery));
        if (!filters.isEmpty()) bool.put("filter", filters);

        List<Object> sort = sort(query);
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("from", query.page() * query.size());
        body.put("size", query.size());
        body.put("track_total_hits", true);
        body.put("_source", List.of("productId", "name"));
        body.put("query", Map.of("bool", bool));
        body.put("sort", sort);

        JsonNode response = elastic.post(
            "/" + elastic.encodePath(elastic.alias()) + "/_search",
            body
        );

        List<Long> ids = new ArrayList<>();
        for (JsonNode hit : response.path("hits").path("hits")) {
            ids.add(hit.path("_source").path("productId").asLong());
        }
        long total = response.path("hits").path("total").path("value").asLong(ids.size());

        List<String> suggestions = query.query().isBlank()
            ? List.of()
            : suggest(query.query(), 5);

        return new CatalogSearchEngineResult(ids, total, suggestions);
    }

    @Override
    public List<String> suggest(String query, int limit) {
        if (query == null || query.isBlank()) return List.of();

        Map<String, Object> body = Map.of(
            "size", Math.max(1, Math.min(10, limit)),
            "_source", List.of("name"),
            "query", Map.of(
                "multi_match", Map.of(
                    "query", query,
                    "type", "bool_prefix",
                    "fields", List.of(
                        "name.suggest",
                        "name.suggest._2gram",
                        "name.suggest._3gram"
                    )
                )
            ),
            "sort", List.of(
                Map.of("_score", "desc"),
                Map.of("productId", "asc")
            )
        );

        JsonNode response = elastic.post(
            "/" + elastic.encodePath(elastic.alias()) + "/_search",
            body
        );

        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (JsonNode hit : response.path("hits").path("hits")) {
            String name = hit.path("_source").path("name").asText("");
            if (!name.isBlank()) names.add(name);
        }
        return names.stream().limit(limit).toList();
    }

    private List<Object> sort(CatalogSearchQuery query) {
        return switch (query.sort()) {
            case PRICE_ASC -> List.of(
                Map.of("minPrice", Map.of("order", "asc")),
                Map.of("productId", Map.of("order", "asc"))
            );
            case PRICE_DESC -> List.of(
                Map.of("minPrice", Map.of("order", "desc")),
                Map.of("productId", Map.of("order", "asc"))
            );
            case NEWEST -> List.of(
                Map.of("publishedAt", Map.of("order", "desc")),
                Map.of("productId", Map.of("order", "asc"))
            );
            case RELEVANCE -> query.query().isBlank()
                ? List.of(
                    Map.of("publishedAt", Map.of("order", "desc")),
                    Map.of("productId", Map.of("order", "asc"))
                )
                : List.of(
                    Map.of("_score", Map.of("order", "desc")),
                    Map.of("publishedAt", Map.of("order", "desc")),
                    Map.of("productId", Map.of("order", "asc"))
                );
        };
    }
}
