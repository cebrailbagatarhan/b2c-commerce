package com.harf29.commerce.catalog.sync;

import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class CatalogSyncService {
    private final CatalogGateway gateway;
    private final CatalogProjectionWriter projectionWriter;
    private final CatalogSyncRunRepository runs;

    public CatalogSyncService(
        CatalogGateway gateway,
        CatalogProjectionWriter projectionWriter,
        CatalogSyncRunRepository runs
    ) {
        this.gateway = gateway;
        this.projectionWriter = projectionWriter;
        this.runs = runs;
    }

    public CatalogSyncResult sync(CatalogSyncMode mode) {
        String source = gateway.source();
        String startingWatermark = mode == CatalogSyncMode.DELTA
            ? runs.lastSuccessfulWatermark(source).orElse(null)
            : null;

        long runId = runs.start(source, mode, startingWatermark);
        CatalogSyncCounters counters = new CatalogSyncCounters();
        String resultingWatermark = startingWatermark;

        try {
            if (!gateway.configured()) {
                throw new CatalogSyncException(
                    "Catalog gateway [" + source + "] is disabled or not configured."
                );
            }

            String cursor = null;
            Set<String> visitedCursors = new HashSet<>();

            while (true) {
                CatalogSyncPage page = gateway.fetch(new CatalogSyncRequest(mode, startingWatermark, cursor));
                if (page == null) {
                    throw new CatalogSyncException("Catalog gateway returned a null page.");
                }

                for (CatalogProductSnapshot snapshot : page.products()) {
                    try {
                        CatalogProjectionWriter.ProjectionOutcome outcome =
                            projectionWriter.apply(runId, snapshot);
                        counters.add(outcome);
                    } catch (RuntimeException exception) {
                        counters.markFailed();
                        runs.recordError(runId, "PRODUCT", snapshot.erpProductId(), exception);
                        throw exception;
                    }
                }

                if (page.watermark() != null && !page.watermark().isBlank()) {
                    resultingWatermark = page.watermark();
                }

                if (page.complete()) {
                    break;
                }

                String nextCursor = page.nextCursor();
                if (!visitedCursors.add(nextCursor)) {
                    throw new CatalogSyncException("Catalog gateway cursor loop detected: " + nextCursor);
                }
                cursor = nextCursor;
            }

            if (mode == CatalogSyncMode.FULL) {
                projectionWriter.reconcileCompletedFullSync(runId);
            }

            runs.succeed(runId, counters, resultingWatermark);
            return new CatalogSyncResult(
                runId,
                source,
                mode,
                counters.seen(),
                counters.created(),
                counters.updated(),
                counters.unchanged(),
                counters.stale(),
                resultingWatermark
            );
        } catch (RuntimeException exception) {
            runs.fail(runId, counters, exception);
            if (exception instanceof CatalogSyncException catalogSyncException) {
                throw catalogSyncException;
            }
            throw new CatalogSyncException(
                "Catalog sync failed for source [" + source + "].",
                exception
            );
        }
    }
}
