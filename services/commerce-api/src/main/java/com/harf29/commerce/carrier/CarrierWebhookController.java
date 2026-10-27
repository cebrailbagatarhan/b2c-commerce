package com.harf29.commerce.carrier;

import com.harf29.commerce.carrier.CarrierGateway.CarrierWebhookException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public by design (carriers hold no session or CSRF token). Authenticity comes only from the
 * gateway's signature verification over the raw body. Nothing from the payload or headers is logged
 * and the raw body is never stored (only its SHA-256).
 */
@RestController
@RequestMapping("/api/v1/carriers/webhooks")
public class CarrierWebhookController {
    private final CarrierGateway gateway;
    private final CarrierTrackingService tracking;

    public CarrierWebhookController(CarrierGateway gateway, CarrierTrackingService tracking) {
        this.gateway = gateway;
        this.tracking = tracking;
    }

    @PostMapping("/{provider}")
    public ResponseEntity<Map<String, Object>> receive(
        @PathVariable String provider, @RequestBody byte[] rawBody, HttpServletRequest request
    ) {
        if (!gateway.enabled() || !gateway.providerId().equalsIgnoreCase(provider)) {
            throw new CarrierWebhookException(404, "Kargo sağlayıcısı etkin değil.");
        }
        Map<String, String> headers = new HashMap<>();
        for (String name : Collections.list(request.getHeaderNames())) {
            headers.put(name.toLowerCase(Locale.ROOT), request.getHeader(name));
        }
        var event = gateway.verifyAndParseTracking(rawBody, headers);
        var result = tracking.process(gateway.providerId(), event, "WEBHOOK", CarrierTrackingService.sha256(rawBody));
        return ResponseEntity.ok(Map.of("received", true, "duplicate", result.duplicate()));
    }

    @ExceptionHandler(CarrierWebhookException.class)
    ResponseEntity<Map<String, String>> error(CarrierWebhookException exception) {
        return ResponseEntity.status(exception.status()).body(Map.of("error", exception.getMessage()));
    }
}
