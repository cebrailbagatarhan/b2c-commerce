package com.harf29.commerce.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SearchIndexOutboxWorkerTests {
    private final SearchIndexOutboxRepository outbox = mock(SearchIndexOutboxRepository.class);
    private final SearchIndexDocumentRepository documents = mock(SearchIndexDocumentRepository.class);
    private final ElasticsearchHttpClient elastic = mock(ElasticsearchHttpClient.class);
    private final ElasticsearchIndexManager indices = mock(ElasticsearchIndexManager.class);
    private final SearchIndexOutboxWorker worker =
        new SearchIndexOutboxWorker(outbox, documents, elastic, indices, 120, 5, 300);

    private final SearchIndexOutboxEntry entry = new SearchIndexOutboxEntry(1, 42, 1, 8, Instant.now());

    @Test
    void disabledSearchNeverClaimsEvents() {
        when(elastic.enabled()).thenReturn(false);

        assertThat(worker.runOnce("w")).isFalse();

        verifyNoInteractions(outbox);
    }

    @Test
    void transientOutageReleasesWithoutBurningAnAttemptAndStopsDraining() {
        when(elastic.enabled()).thenReturn(true);
        when(outbox.claimNext("w")).thenReturn(Optional.of(entry));
        when(documents.findPublicById(42)).thenThrow(new SearchEngineUnavailableException("down"));

        assertThat(worker.runOnce("w")).isFalse();

        verify(outbox).release(eq(entry), eq("w"), any(), any(Duration.class));
        verify(outbox, never()).fail(any(), any(), any(), any());
    }

    @Test
    void permanentEngineRejectionStillConsumesAttempts() {
        when(elastic.enabled()).thenReturn(true);
        when(outbox.claimNext("w")).thenReturn(Optional.of(entry));
        when(documents.findPublicById(42))
            .thenThrow(new SearchEngineUnavailableException("HTTP 400", false));

        assertThat(worker.runOnce("w")).isTrue();

        verify(outbox).fail(eq(entry), eq("w"), any(), any(Duration.class));
        verify(outbox, never()).release(any(), any(), any(), any());
    }
}
