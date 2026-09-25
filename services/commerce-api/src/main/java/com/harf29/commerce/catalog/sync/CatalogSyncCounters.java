package com.harf29.commerce.catalog.sync;

import com.harf29.commerce.catalog.sync.CatalogProjectionWriter.ProjectionOutcome;
import com.harf29.commerce.catalog.sync.CatalogProjectionWriter.SyncOperation;

public final class CatalogSyncCounters {
    private int seen;
    private int created;
    private int updated;
    private int unchanged;
    private int stale;
    private int failed;

    public void add(ProjectionOutcome outcome) {
        seen += outcome.operations().size();
        created += Math.toIntExact(outcome.count(SyncOperation.CREATE));
        updated += Math.toIntExact(outcome.count(SyncOperation.UPDATE));
        unchanged += Math.toIntExact(outcome.count(SyncOperation.UNCHANGED));
        stale += Math.toIntExact(outcome.count(SyncOperation.STALE));
    }

    public void markFailed() {
        failed++;
    }

    public int seen() { return seen; }
    public int created() { return created; }
    public int updated() { return updated; }
    public int unchanged() { return unchanged; }
    public int stale() { return stale; }
    public int failed() { return failed; }
}
