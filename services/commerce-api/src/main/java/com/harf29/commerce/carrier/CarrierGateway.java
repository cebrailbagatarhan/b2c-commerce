package com.harf29.commerce.carrier;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * Port to a cargo carrier. No real carrier adapter exists yet: the endpoints, service codes, label
 * format, signature scheme and tracking vocabulary of a real carrier must come from that carrier's
 * own documentation and sandbox (DIS_BAGIMLILIK). Until then {@link DisabledCarrierGateway} is the
 * default and staff enter tracking manually exactly as before.
 *
 * <p>Contract for implementations:
 * <ul>
 *   <li>{@link #createShipment} MUST be idempotent on {@link ShipmentRequest#idempotencyKey()}: a
 *       repeated call returns the existing shipment and never creates a second one.</li>
 *   <li>{@link #queryShipment} MUST find a shipment by idempotency key (or carrier id) so a caller can
 *       recover from a timeout without re-sending.</li>
 *   <li>{@link #cancelShipment} MUST be idempotent (cancelling an already cancelled shipment succeeds)
 *       and MUST throw {@link PermanentCarrierException} when the carrier refuses (e.g. already picked up).</li>
 *   <li>{@link #verifyAndParseTracking} MUST verify the carrier's signature over the raw body and must
 *       never log the body, headers or secrets.</li>
 *   <li>A public tracking URL is returned only when the carrier itself provides one. This system never
 *       builds a tracking URL from a tracking number.</li>
 * </ul>
 * Recipient data reaches the carrier only through this port.
 */
public interface CarrierGateway {
    String providerId();

    /** Carrier name shown to staff and customers; never a brand the adapter does not really serve. */
    String displayName();

    /** false means no carrier is configured and the manual shipment entry flow stays in charge. */
    boolean enabled();

    /**
     * Creates the shipment and its label.
     *
     * @throws TransientCarrierException the carrier was reachable but could not take the shipment now
     * @throws CarrierTimeoutException the outcome is unknown; the shipment may exist
     * @throws PermanentCarrierException the carrier rejected the shipment; retrying will not help
     */
    ShipmentReceipt createShipment(ShipmentRequest request);

    /** Looks a shipment up by idempotency key and/or carrier id; empty when the carrier has none. */
    Optional<ShipmentReceipt> queryShipment(String idempotencyKey, String carrierShipmentId);

    void cancelShipment(String carrierShipmentId, String idempotencyKey);

    /**
     * @throws CarrierWebhookException 401 for an invalid signature, 400 for an unreadable body
     */
    NormalizedTrackingEvent verifyAndParseTracking(byte[] rawBody, Map<String, String> headers);

    enum TrackingStatus {
        CREATED, PICKED_UP, IN_TRANSIT, OUT_FOR_DELIVERY, DELIVERED, DELIVERY_FAILED, RETURNED_TO_SENDER
    }

    enum LabelFormat { PDF, ZPL }

    record Sender(String companyName, String addressLine, String district, String city, String postalCode, String phone) {}

    record Recipient(
        String name, String phone, String addressLine1, String addressLine2,
        String district, String city, String postalCode
    ) {}

    /** cashOnDelivery is always false: this store takes no cash on delivery. */
    record ShipmentRequest(
        String idempotencyKey,
        String orderKey,
        String packageKey,
        Sender sender,
        Recipient recipient,
        int parcelCount,
        BigDecimal desi,
        BigDecimal weightKg,
        boolean cashOnDelivery
    ) {}

    /** {@code labelContent} may be null only when a status query could not re-fetch the label. */
    record ShipmentReceipt(
        String carrierShipmentId,
        String trackingNumber,
        LabelFormat labelFormat,
        byte[] labelContent,
        String publicTrackingUrl
    ) {}

    record NormalizedTrackingEvent(
        String providerEventId,
        String carrierShipmentId,
        String trackingNumber,
        TrackingStatus status,
        OffsetDateTime occurredAt,
        String location
    ) {}

    class TransientCarrierException extends RuntimeException {
        public TransientCarrierException(String message) { super(message); }
    }

    class CarrierTimeoutException extends RuntimeException {
        public CarrierTimeoutException(String message) { super(message); }
    }

    class PermanentCarrierException extends RuntimeException {
        public PermanentCarrierException(String message) { super(message); }
    }

    class CarrierWebhookException extends RuntimeException {
        private final int status;

        public CarrierWebhookException(int status, String message) {
            super(message);
            this.status = status;
        }

        public int status() { return status; }
    }
}
