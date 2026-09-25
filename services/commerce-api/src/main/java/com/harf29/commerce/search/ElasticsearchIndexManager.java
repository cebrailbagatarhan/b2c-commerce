package com.harf29.commerce.search;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class ElasticsearchIndexManager {
    private static final DateTimeFormatter INDEX_TIME =
        DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS").withZone(ZoneOffset.UTC);

    private final ElasticsearchHttpClient elastic;
    private final ObjectMapper json;

    public ElasticsearchIndexManager(ElasticsearchHttpClient elastic, ObjectMapper json) {
        this.elastic = elastic;
        this.json = json;
    }

    public String createVersionedIndex() {
        String index = elastic.alias() + "-" + INDEX_TIME.format(Instant.now());
        Map<String, Object> body = Map.of(
            "settings", Map.of(
                "analysis", Map.of(
                    "filter", Map.of(
                        "turkish_stop", Map.of("type", "stop", "stopwords", "_turkish_"),
                        "turkish_stemmer", Map.of("type", "stemmer", "language", "turkish")
                    ),
                    "analyzer", Map.of(
                        "turkish_catalog", Map.of(
                            "type", "custom",
                            "tokenizer", "standard",
                            "filter", List.of("lowercase", "asciifolding", "turkish_stop", "turkish_stemmer")
                        )
                    )
                )
            ),
            "mappings", Map.of(
                "dynamic", false,
                "properties", Map.ofEntries(
                    Map.entry("productId", Map.of("type", "long")),
                    Map.entry("slug", Map.of("type", "keyword")),
                    Map.entry("name", Map.of(
                        "type", "text",
                        "analyzer", "turkish_catalog",
                        "fields", Map.of(
                            "raw", Map.of("type", "keyword"),
                            "suggest", Map.of("type", "search_as_you_type", "analyzer", "turkish_catalog")
                        )
                    )),
                    Map.entry("description", Map.of("type", "text", "analyzer", "turkish_catalog")),
                    Map.entry("brandSlug", Map.of("type", "keyword")),
                    Map.entry("brandName", Map.of(
                        "type", "text",
                        "analyzer", "turkish_catalog",
                        "fields", Map.of("raw", Map.of("type", "keyword"))
                    )),
                    Map.entry("categorySlugs", Map.of("type", "keyword")),
                    Map.entry("skuCodes", Map.of("type", "keyword")),
                    Map.entry("barcodes", Map.of("type", "keyword")),
                    Map.entry("minPrice", Map.of("type", "scaled_float", "scaling_factor", 100)),
                    Map.entry("maxPrice", Map.of("type", "scaled_float", "scaling_factor", 100)),
                    Map.entry("attributes", Map.of("type", "flattened")),
                    Map.entry("publishedAt", Map.of("type", "date"))
                )
            )
        );

        elastic.put("/" + elastic.encodePath(index), body);
        return index;
    }

    public void swapAlias(String newIndex) {
        List<Map<String, Object>> actions = new ArrayList<>();
        JsonNode aliases = elastic.getAllowNotFound("/_alias/" + elastic.encodePath(elastic.alias()));
        if (!notFound(aliases)) {
            for (String oldIndex : aliases.propertyNames()) {
                actions.add(Map.of("remove", Map.of("index", oldIndex, "alias", elastic.alias())));
            }
        }
        actions.add(Map.of("add", Map.of("index", newIndex, "alias", elastic.alias(), "is_write_index", true)));
        elastic.post("/_aliases", Map.of("actions", actions));
    }

    public List<String> aliasIndices() {
        JsonNode aliases = elastic.getAllowNotFound("/_alias/" + elastic.encodePath(elastic.alias()));
        if (notFound(aliases)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        result.addAll(aliases.propertyNames());
        return result;
    }

    private boolean notFound(JsonNode response) {
        return response.has("found") && !response.path("found").asBoolean(true);
    }

    public void deleteIndex(String index) {
        elastic.delete("/" + elastic.encodePath(index));
    }

    public void index(String target, SearchIndexDocument document) {
        elastic.put(
            "/" + elastic.encodePath(target) + "/_doc/" + document.productId() + "?refresh=wait_for",
            asMap(document)
        );
    }

    public void delete(String target, long productId) {
        elastic.delete(
            "/" + elastic.encodePath(target) + "/_doc/" + productId + "?refresh=wait_for"
        );
    }

    public void bulk(String target, List<SearchIndexDocument> documents) {
        if (documents.isEmpty()) return;

        StringBuilder payload = new StringBuilder();
        try {
            for (SearchIndexDocument document : documents) {
                payload.append(json.writeValueAsString(Map.of(
                    "index", Map.of("_index", target, "_id", Long.toString(document.productId()))
                ))).append('\n');
                payload.append(json.writeValueAsString(asMap(document))).append('\n');
            }
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot serialize Elasticsearch bulk payload.", exception);
        }

        JsonNode response = elastic.bulk(payload.toString());
        if (response.path("errors").asBoolean(false)) {
            throw new SearchEngineUnavailableException("Elasticsearch bulk indexing reported item errors.");
        }
    }

    private Map<String, Object> asMap(SearchIndexDocument document) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("productId", document.productId());
        value.put("slug", document.slug());
        value.put("name", document.name());
        value.put("description", document.description());
        value.put("brandSlug", document.brandSlug());
        value.put("brandName", document.brandName());
        value.put("categorySlugs", document.categorySlugs());
        value.put("skuCodes", document.skuCodes());
        value.put("barcodes", document.barcodes());
        value.put("minPrice", document.minPrice());
        value.put("maxPrice", document.maxPrice());
        value.put("attributes", document.attributes());
        value.put("publishedAt", document.publishedAt().toString());
        return value;
    }
}
