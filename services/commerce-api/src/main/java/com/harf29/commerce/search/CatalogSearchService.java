package com.harf29.commerce.search;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class CatalogSearchService {
    private final CatalogSearchEngine engine;
    private final SqlCatalogSearchRepository sqlFallback;
    private final SearchResultHydrator hydrator;

    public CatalogSearchService(
        CatalogSearchEngine engine,
        SqlCatalogSearchRepository sqlFallback,
        SearchResultHydrator hydrator
    ) {
        this.engine = engine;
        this.sqlFallback = sqlFallback;
        this.hydrator = hydrator;
    }

    public CatalogSearchResponse search(CatalogSearchQuery query) {
        CatalogSearchEngineResult result;
        String source;
        try {
            result = engine.search(query);
            source = "ELASTICSEARCH";
        } catch (SearchEngineUnavailableException exception) {
            result = sqlFallback.search(query);
            source = "SQL_FALLBACK";
        }

        List<com.harf29.commerce.catalog.PublicCatalogProductSummary> items =
            hydrator.hydrate(result.productIds());
        int totalPages = result.totalItems() == 0
            ? 0
            : (int) Math.ceil((double) result.totalItems() / query.size());

        return new CatalogSearchResponse(
            items,
            query.page(),
            query.size(),
            result.totalItems(),
            totalPages,
            source,
            result.suggestions()
        );
    }

    public List<String> suggest(String query, int limit) {
        int safeLimit = Math.max(1, Math.min(10, limit));
        try {
            return engine.suggest(query, safeLimit);
        } catch (SearchEngineUnavailableException exception) {
            return sqlFallback.suggest(query, safeLimit);
        }
    }
}
