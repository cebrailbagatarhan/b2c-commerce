package com.harf29.commerce.search;

public interface CatalogSearchEngine {
    CatalogSearchEngineResult search(CatalogSearchQuery query);

    java.util.List<String> suggest(String query, int limit);
}
