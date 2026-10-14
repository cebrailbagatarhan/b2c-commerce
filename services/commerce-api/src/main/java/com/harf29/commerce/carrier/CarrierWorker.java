package com.harf29.commerce.carrier;

import com.harf29.commerce.carrier.CarrierGateway.CarrierTimeoutException;
import com.harf29.commerce.carrier.CarrierGateway.PermanentCarrierException;
import com.harf29.commerce.carrier.CarrierGateway.ShipmentReceipt;
import com.harf29.commerce.carrier.CarrierShipmentService.Claimed;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Creates carrier shipments. Off by default (CARRIER_WORKER_ENABLED) and a no-op while the gateway
 * is disabled. Safe on several instances (SKIP LOCKED + lease).
 *
 * <p>Duplicate protection: the idempotency key is stable; after a timeout, a lost lease or any
 * unknown outcome the carrier is asked for the shipment by that key before a create is retried.
 * Nothing from the order, the address or the carrier answer is logged.
 */
@Component
public class CarrierWorker {
    private static final Logger log = LoggerFactory.getLogger(CarrierWorker.class);

    private final CarrierProperties properties;
    private final CarrierGateway gateway;
    private final CarrierShipmentService service;
    private final String workerId = "carrier-" + UUID.randomUUID().toString().substring(0, 8);

    public CarrierWorker(CarrierProperties properties, CarrierGateway gateway, CarrierShipmentService service) {
        this.properties = properties;
        this.gateway = gateway;
        this.service = service;
    }

    @Scheduled(
        fixedDelayString = "${carrier.worker-delay-ms:5000}",
        initialDelayString = "${carrier.worker-initial-delay-ms:5000}"
    )
    public void run() {
        if (!properties.isWorkerEnabled()) return;
        try {
            runOnce();
        } catch (RuntimeException exception) {
            log.warn("Kargo işçisi turu başarısız: {}", exception.getClass().getSimpleName());
        }
    }

    /** Processes up to one batch of due jobs; returns how many reached CREATED. */
    public int runOnce() {
        if (!gateway.enabled()) return 0;
        int created = 0;
        int limit = Math.max(1, Math.min(properties.getBatchSize(), 100));
        for (int i = 0; i < limit; i++) {
            Optional<Claimed> claimed = service.claim(workerId);
            if (claimed.isEmpty()) break;
            if (process(claimed.get())) created++;
        }
        return created;
    }

    private boolean process(Claimed job) {
        try {
            if (job.outcomeUnknown()) {
                Optional<ShipmentReceipt> existing = gateway.queryShipment(job.idempotencyKey(), null);
                if (existing.isPresent()) return service.finishCreated(job, existing.get());
                if (!service.extendLease(job)) return false;
            }
            ShipmentReceipt receipt = gateway.createShipment(service.buildRequest(job));
            if (receipt == null || blank(receipt.carrierShipmentId()) || blank(receipt.trackingNumber())) {
                service.finishFailure(job, new IllegalStateException("Kargo firması takip numarası döndürmedi."), false, true);
                return false;
            }
            return service.finishCreated(job, receipt);
        } catch (PermanentCarrierException exception) {
            service.finishFailure(job, exception, true, false);
        } catch (CarrierTimeoutException exception) {
            return recoverFromTimeout(job, exception);
        } catch (RuntimeException exception) {
            service.finishFailure(job, exception, false, job.outcomeUnknown());
        }
        return false;
    }

    /** Timeout: ask the carrier by idempotency key. Found = done; absent = safe to retry; unreachable = stay unknown. */
    private boolean recoverFromTimeout(Claimed job, CarrierTimeoutException timeout) {
        try {
            Optional<ShipmentReceipt> existing = gateway.queryShipment(job.idempotencyKey(), null);
            if (existing.isPresent()) return service.finishCreated(job, existing.get());
            service.finishFailure(job, timeout, false, false);
        } catch (RuntimeException queryFailure) {
            service.finishFailure(job, timeout, false, true);
        }
        return false;
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
