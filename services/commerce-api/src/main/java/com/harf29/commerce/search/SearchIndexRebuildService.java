package com.harf29.commerce.search;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class SearchIndexRebuildService {
    private static final int BATCH_SIZE = 250;

    private final ElasticsearchHttpClient elastic;
    private final ElasticsearchIndexManager indices;
    private final SearchIndexDocumentRepository documents;

    public SearchIndexRebuildService(
        ElasticsearchHttpClient elastic,
        ElasticsearchIndexManager indices,
        SearchIndexDocumentRepository documents
    ) {
        this.elastic = elastic;
        this.indices = indices;
        this.documents = documents;
    }

    public RebuildResult rebuild() {
        if (!elastic.enabled()) {
            throw new SearchEngineUnavailableException("Cannot rebuild search index while Elasticsearch is disabled.");
        }

        String newIndex = indices.createVersionedIndex();
        long indexed = 0;
        long cursor = 0;

        try {
            while (true) {
                List<Long> ids = documents.publicIdsAfter(cursor, BATCH_SIZE);
                if (ids.isEmpty()) break;

                List<SearchIndexDocument> batch = new ArrayList<>();
                for (Long id : ids) {
                    documents.findPublicById(id).ifPresent(batch::add);
                    cursor = Math.max(cursor, id);
                }
                indices.bulk(newIndex, batch);
                indexed += batch.size();

                if (ids.size() < BATCH_SIZE) break;
            }

            List<String> oldIndices = indices.aliasIndices();
            indices.swapAlias(newIndex);
            for (String oldIndex : oldIndices) {
                if (!oldIndex.equals(newIndex)) {
                    indices.deleteIndex(oldIndex);
                }
            }
            return new RebuildResult(newIndex, indexed);
        } catch (RuntimeException exception) {
            indices.deleteIndex(newIndex);
            throw exception;
        }
    }

    public record RebuildResult(String index, long indexedDocuments) {}
}
