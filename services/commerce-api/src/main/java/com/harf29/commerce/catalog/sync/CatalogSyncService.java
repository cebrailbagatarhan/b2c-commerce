package com.harf29.commerce.catalog.sync;

import java.util.HashSet;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class CatalogSyncService {
    private static final Logger log = LoggerFactory.getLogger(CatalogSyncService.class);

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

            RuntimeException firstFailure = null;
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
                        // Isolate the bad product: keep syncing the rest, but never advance the
                        // watermark or reconcile, and fail the run at the end so it is retried.
                        log.warn("Catalog sync run {} could not apply product [{}]: {}",
                            runId, snapshot.erpProductId(), exception.getClass().getSimpleName());
                        try {
                            runs.recordError(runId, "PRODUCT", snapshot.erpProductId(), exception);
                        } catch (RuntimeException recordFailure) {
                            log.warn("Catalog sync run {} could not record error for product [{}].",
                                runId, snapshot.erpProductId());
                        }
                        if (firstFailure == null) {
                            firstFailure = exception;
                        }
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

            if (counters.failed() > 0) {
                // The failed run keeps its starting watermark (only SUCCEEDED runs advance it),
                // so the next DELTA re-reads the failed products. FULL reconciliation is skipped
                // because a failed product must not be treated as absent from the ERP.
                throw new CatalogSyncException(
                    counters.failed() + " product(s) failed during catalog sync for source [" + source
                        + "]; first error: " + firstFailure.getMessage(),
                    firstFailure
                );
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
