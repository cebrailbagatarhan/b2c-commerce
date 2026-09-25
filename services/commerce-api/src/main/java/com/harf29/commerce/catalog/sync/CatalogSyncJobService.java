package com.harf29.commerce.catalog.sync;

import com.harf29.commerce.jobs.DurableJobQueue;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
public class CatalogSyncJobService {
    public static final String JOB_TYPE = "CATALOG_SYNC";

    private final DurableJobQueue jobs;

    public CatalogSyncJobService(DurableJobQueue jobs) {
        this.jobs = jobs;
    }

    public long enqueue(CatalogSyncMode mode) {
        CatalogSyncJobPayload payload = new CatalogSyncJobPayload(mode);
        return jobs.enqueue(
            JOB_TYPE,
            "catalog-sync:" + mode.name(),
            payload.toJson(),
            5,
            Instant.now()
        );
    }
}
