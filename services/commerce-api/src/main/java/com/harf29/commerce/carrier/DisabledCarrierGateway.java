package com.harf29.commerce.carrier;

import java.util.Map;
import java.util.Optional;

/** Default gateway: never fakes success. The manual shipment entry flow stays exactly as it was. */
public class DisabledCarrierGateway implements CarrierGateway {
    public static final String ID = "disabled";
    public static final String MESSAGE = "Kargo entegrasyonu yapılandırılmadı";

    @Override public String providerId() { return ID; }
    @Override public String displayName() { return ""; }
    @Override public boolean enabled() { return false; }

    @Override
    public ShipmentReceipt createShipment(ShipmentRequest request) { throw new IllegalStateException(MESSAGE); }

    @Override
    public Optional<ShipmentReceipt> queryShipment(String idempotencyKey, String carrierShipmentId) {
        throw new IllegalStateException(MESSAGE);
    }

    @Override
    public void cancelShipment(String carrierShipmentId, String idempotencyKey) { throw new IllegalStateException(MESSAGE); }

    @Override
    public NormalizedTrackingEvent verifyAndParseTracking(byte[] rawBody, Map<String, String> headers) {
        throw new CarrierWebhookException(404, "Kargo sağlayıcısı etkin değil.");
    }
}
