package com.harf29.commerce.orderexport;

import com.harf29.commerce.orderexport.OrderExportGateway.ExportReceipt;
import com.harf29.commerce.orderexport.OrderExportGateway.ExportTimeoutException;
import com.harf29.commerce.orderexport.OrderExportGateway.PermanentExportException;
import com.harf29.commerce.orderexport.OrderExportService.Claimed;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Exports paid orders to the ERP. Disabled by default (ORDER_EXPORT_WORKER_ENABLED); even when
 * enabled it does nothing while the gateway is not configured, leaving jobs PENDING with a clear
 * reason and without consuming attempts. Safe to run on several instances (SKIP LOCKED + lease).
 *
 * <p>Duplicate protection: the external key is stable; after a timeout, a lost lease or any
 * unknown outcome the ERP is asked for the document by that key before an export is retried.
 */
@Component
public class OrderExportWorker {
    private static final Logger log = LoggerFactory.getLogger(OrderExportWorker.class);

    private final OrderExportProperties properties;
    private final OrderExportGateway gateway;
    private final OrderExportService service;
    private final String workerId = "export-" + UUID.randomUUID().toString().substring(0, 8);

    public OrderExportWorker(OrderExportProperties properties, OrderExportGateway gateway, OrderExportService service) {
        this.properties = properties;
        this.gateway = gateway;
        this.service = service;
    }

    @Scheduled(
        fixedDelayString = "${order-export.worker-delay-ms:5000}",
        initialDelayString = "${order-export.worker-initial-delay-ms:5000}"
    )
    public void run() {
        if (!properties.isWorkerEnabled()) return;
        try {
            runOnce();
        } catch (RuntimeException exception) {
            log.warn("Sipariş aktarım işçisi turu başarısız: {}", exception.getClass().getSimpleName());
        }
    }

    /** Processes up to one batch of due jobs; returns how many reached EXPORTED. */
    public int runOnce() {
        if (!gateway.enabled()) {
            service.noteGatewayDisabled();
            return 0;
        }
        int exported = 0;
        int limit = Math.max(1, Math.min(properties.getBatchSize(), 100));
        for (int i = 0; i < limit; i++) {
            Optional<Claimed> claimed = service.claim(workerId);
            if (claimed.isEmpty()) break;
            if (process(claimed.get())) exported++;
        }
        return exported;
    }

    private boolean process(Claimed job) {
        try {
            if (job.outcomeUnknown()) {
                // A previous attempt may have reached the ERP: look before sending again.
                Optional<ExportReceipt> existing = gateway.findByExternalKey(job.externalKey());
                if (existing.isPresent()) return service.finishExported(job, existing.get().documentRef());
                if (!service.extendLease(job)) return false;
            }
            var payload = service.buildPayload(job);
            ExportReceipt receipt = gateway.export(payload);
            if (receipt == null || receipt.documentRef() == null || receipt.documentRef().isBlank()) {
                service.finishFailure(job, new IllegalStateException("ERP belge referansı döndürmedi."), false, true);
                return false;
            }
            return service.finishExported(job, receipt.documentRef());
        } catch (PermanentExportException exception) {
            service.finishFailure(job, exception, true, false);
        } catch (ExportTimeoutException exception) {
            return recoverFromTimeout(job, exception);
        } catch (RuntimeException exception) {
            // Transient ERP/adapter failure. If the query step itself failed we do not know the outcome.
            service.finishFailure(job, exception, false, job.outcomeUnknown());
        }
        return false;
    }

    /** Timeout: ask the ERP by external key. Found = done; absent = safe to retry; unreachable = stay unknown. */
    private boolean recoverFromTimeout(Claimed job, ExportTimeoutException timeout) {
        try {
            Optional<ExportReceipt> existing = gateway.findByExternalKey(job.externalKey());
            if (existing.isPresent()) {
                return service.finishExported(job, existing.get().documentRef());
            }
            service.finishFailure(job, timeout, false, false);
        } catch (RuntimeException queryFailure) {
            service.finishFailure(job, timeout, false, true);
        }
        return false;
    }
}
