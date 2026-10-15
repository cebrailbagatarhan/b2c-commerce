package com.harf29.commerce.catalog.admin;

import com.harf29.commerce.catalog.admin.CatalogExportJobService.Claimed;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Builds queued SKU export files and deletes expired ones. On by default (it only reads the catalog and writes its
 * own tables); Off by default like the other workers; {@code CATALOG_EXPORT_WORKER_ENABLED=true} turns it on. Safe on several instances (SKIP LOCKED + lease).
 */
@Component
public class CatalogExportJobWorker {
    private static final Logger log = LoggerFactory.getLogger(CatalogExportJobWorker.class);

    private final CatalogExportJobService service;
    private final boolean enabled;
    private final String workerId = "catalog-export-" + UUID.randomUUID().toString().substring(0, 8);

    public CatalogExportJobWorker(
        CatalogExportJobService service,
        @Value("${catalog.export.async.worker-enabled:${CATALOG_EXPORT_WORKER_ENABLED:false}}") boolean enabled
    ) {
        this.service = service;
        this.enabled = enabled;
    }

    @Scheduled(
        fixedDelayString = "${catalog.export.async.worker-delay-ms:3000}",
        initialDelayString = "${catalog.export.async.worker-initial-delay-ms:5000}"
    )
    public void run() {
        if (!enabled) return;
        try {
            runOnce();
        } catch (RuntimeException exception) {
            log.warn("Katalog dışa aktarma işçisi turu başarısız: {}", exception.getClass().getSimpleName());
        }
    }

    /** One job per round (a large export is heavy); returns how many jobs were processed. Also cleans up expired files. */
    public int runOnce() {
        service.cleanup();
        Optional<Claimed> claimed = service.claim(workerId);
        if (claimed.isEmpty()) return 0;
        service.process(claimed.get());
        return 1;
    }
}
