package com.harf29.commerce.invoicing;

import com.harf29.commerce.invoicing.InvoiceDocumentService.Claimed;
import com.harf29.commerce.invoicing.InvoiceGateway.DocumentFormat;
import com.harf29.commerce.invoicing.InvoiceGateway.InvoiceRejectedException;
import com.harf29.commerce.invoicing.InvoiceGateway.InvoiceTimeoutException;
import com.harf29.commerce.invoicing.InvoiceGateway.InvoiceTransientException;
import com.harf29.commerce.invoicing.InvoiceGateway.IssueResult;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Issues e-fatura / e-arşiv documents. Disabled by default (INVOICE_WORKER_ENABLED); even when
 * enabled it does nothing while the gateway is not configured, leaving jobs PENDING with a clear
 * reason and without consuming attempts. Safe on several instances (SKIP LOCKED + lease).
 *
 * <p>Duplicate protection: the idempotency key is stable; after a timeout, a lost lease or any
 * unknown outcome the provider is asked for the document by that key before an issue is retried.
 * Nothing about the order (personal data) is logged: only exception class names.
 */
@Component
public class InvoiceWorker {
    private static final Logger log = LoggerFactory.getLogger(InvoiceWorker.class);

    private final InvoiceProperties properties;
    private final InvoiceGateway gateway;
    private final InvoiceDocumentService service;
    private final String workerId = "invoice-" + UUID.randomUUID().toString().substring(0, 8);

    public InvoiceWorker(InvoiceProperties properties, InvoiceGateway gateway, InvoiceDocumentService service) {
        this.properties = properties;
        this.gateway = gateway;
        this.service = service;
    }

    @Scheduled(
        fixedDelayString = "${invoicing.worker-delay-ms:5000}",
        initialDelayString = "${invoicing.worker-initial-delay-ms:5000}"
    )
    public void run() {
        if (!properties.isWorkerEnabled()) return;
        try {
            runOnce();
        } catch (RuntimeException exception) {
            log.warn("Fatura işçisi turu başarısız: {}", exception.getClass().getSimpleName());
        }
    }

    /** Processes up to one batch of due documents; returns how many reached ISSUED. */
    public int runOnce() {
        if (!gateway.enabled()) {
            service.noteGatewayDisabled();
            return 0;
        }
        int issued = 0;
        int limit = Math.max(1, Math.min(properties.getBatchSize(), 100));
        for (int i = 0; i < limit; i++) {
            Optional<Claimed> claimed = service.claim(workerId);
            if (claimed.isEmpty()) break;
            if (process(claimed.get())) issued++;
        }
        return issued;
    }

    private boolean process(Claimed job) {
        try {
            if (job.outcomeUnknown()) {
                // A previous attempt may have reached the provider: look before sending again.
                Optional<IssueResult> existing = gateway.queryByIdempotencyKey(job.idempotencyKey());
                if (existing.isPresent()) return handle(job, existing.get());
                if (!service.extendLease(job)) return false;
            }
            return handle(job, create(job));
        } catch (InvoiceRejectedException exception) {
            service.finishRejected(job, exception.code());
        } catch (InvoiceTimeoutException exception) {
            return recoverFromTimeout(job, exception);
        } catch (InvoiceTransientException exception) {
            // Provider says it did not create anything; but if the status query that preceded failed, stay unknown.
            service.finishFailure(job, "TRANSIENT", exception.code(), job.outcomeUnknown());
        } catch (RuntimeException exception) {
            // Unclassified adapter failure: we cannot prove nothing was created, so query before any resend.
            log.warn("Fatura sağlayıcı çağrısı beklenmeyen hata verdi: {}", exception.getClass().getSimpleName());
            service.finishFailure(job, "INTERNAL", exception.getClass().getSimpleName(), true);
        }
        return false;
    }

    /** The provider call that creates the legal document, by kind. */
    private IssueResult create(Claimed job) {
        if (job.isSale()) return gateway.issue(service.buildPayload(job), job.idempotencyKey());
        if (job.originalProviderDocumentId() == null || job.originalProviderDocumentId().isBlank()) {
            throw new InvoiceRejectedException("original_document_missing");
        }
        if ("CANCEL".equals(job.kind())) {
            return gateway.cancel(job.originalProviderDocumentId(), InvoiceCreditService.CANCEL_REASON, job.idempotencyKey());
        }
        return gateway.issueReturn(service.buildPayload(job), job.originalProviderDocumentId(), job.idempotencyKey());
    }

    /** Timeout: ask the provider by idempotency key. Found = handle; absent = safe to retry; unreachable = stay unknown. */
    private boolean recoverFromTimeout(Claimed job, InvoiceTimeoutException timeout) {
        try {
            Optional<IssueResult> existing = gateway.queryByIdempotencyKey(job.idempotencyKey());
            if (existing.isPresent()) return handle(job, existing.get());
            service.finishFailure(job, "TIMEOUT", timeout.code(), false);
        } catch (RuntimeException queryFailure) {
            service.finishFailure(job, "TIMEOUT", timeout.code(), true);
        }
        return false;
    }

    private boolean handle(Claimed job, IssueResult result) {
        if (result == null || result.status() == null) {
            service.finishFailure(job, "MISSING_REFERENCE", "empty_result", true);
            return false;
        }
        switch (result.status()) {
            case REJECTED -> {
                service.finishRejected(job, result.rejectionCode());
                return false;
            }
            case PROCESSING -> {
                service.markProcessing(job);
                return false;
            }
            default -> { }
        }
        if (result.providerDocumentId() == null || result.providerDocumentId().isBlank()
            || result.documentNumber() == null || result.documentNumber().isBlank()) {
            service.finishFailure(job, "MISSING_REFERENCE", "missing_reference", true);
            return false;
        }
        if (!service.finishIssued(job, result)) return false;
        fetchFilesBestEffort(job, result);
        return true;
    }

    /**
     * The legal document exists once ISSUED is recorded; a failing file fetch must not undo that.
     * Missing files are fetched lazily on first download.
     */
    private void fetchFilesBestEffort(Claimed job, IssueResult result) {
        for (DocumentFormat format : DocumentFormat.values()) {
            try {
                service.storeFile(job.id(), gateway.fetchDocument(result.providerDocumentId(), format));
            } catch (RuntimeException exception) {
                log.warn("Fatura dosyası şimdilik alınamadı ({}): {}", format, exception.getClass().getSimpleName());
            }
        }
    }
}
