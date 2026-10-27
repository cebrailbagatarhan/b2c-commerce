package com.harf29.commerce.carrier;

import com.harf29.commerce.carrier.CarrierGateway.CarrierWebhookException;
import com.harf29.commerce.carrier.CarrierGateway.TrackingStatus;
import com.harf29.commerce.staff.StaffPrincipal;
import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Staff view and actions for carrier shipments. Everything is role-checked here on the backend.
 * SUPPORT is read-only and does not get the label (it carries the recipient address).
 */
@RestController
@RequestMapping("/api/v1/admin/carrier-shipments")
public class CarrierAdminController {
    private static final String READ = "hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE','SUPPORT')";
    private static final String WRITE = "hasAnyRole('ADMIN','MANAGEMENT','WAREHOUSE')";

    private final CarrierShipmentService shipments;
    private final CarrierTrackingService tracking;
    private final CarrierGateway gateway;

    public CarrierAdminController(CarrierShipmentService shipments, CarrierTrackingService tracking, CarrierGateway gateway) {
        this.shipments = shipments;
        this.tracking = tracking;
        this.gateway = gateway;
    }

    @GetMapping("/orders/{orderKey}")
    @PreAuthorize(READ)
    public CarrierShipmentService.OrderView get(@PathVariable String orderKey) {
        return shipments.view(orderKey);
    }

    @PostMapping("/orders/{orderKey}/ship")
    @PreAuthorize(WRITE)
    public CarrierShipmentService.OrderView ship(
        @AuthenticationPrincipal StaffPrincipal staff,
        @PathVariable String orderKey,
        @RequestBody CarrierShipmentService.RequestInput input
    ) {
        return shipments.request(staff.staffId(), orderKey, input);
    }

    @PostMapping("/orders/{orderKey}/packages/{packageKey}/retry")
    @PreAuthorize(WRITE)
    public CarrierShipmentService.OrderView retry(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @PathVariable String packageKey
    ) {
        return shipments.retry(staff.staffId(), orderKey, packageKey);
    }

    @PostMapping("/orders/{orderKey}/packages/{packageKey}/cancel")
    @PreAuthorize(WRITE)
    public CarrierShipmentService.OrderView cancel(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @PathVariable String packageKey
    ) {
        return shipments.cancel(staff.staffId(), orderKey, packageKey);
    }

    @GetMapping("/orders/{orderKey}/packages/{packageKey}/label")
    @PreAuthorize(WRITE)
    public ResponseEntity<byte[]> label(
        @AuthenticationPrincipal StaffPrincipal staff, @PathVariable String orderKey, @PathVariable String packageKey
    ) {
        CarrierShipmentService.Label label = shipments.label(staff.staffId(), orderKey, packageKey);
        String type = "PDF".equals(label.format()) ? "application/pdf" : "application/octet-stream";
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_TYPE, type)
            .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + label.fileName() + "\"")
            .header("X-Content-Type-Options", "nosniff")
            .cacheControl(CacheControl.noStore())
            .body(label.content());
    }

    public record DemoEventInput(String status, String location) {}

    /** Preview only: emits a signed demo tracking event through the real verification pipeline. */
    @PostMapping("/orders/{orderKey}/packages/{packageKey}/demo-event")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public CarrierShipmentService.OrderView demoEvent(
        @PathVariable String orderKey, @PathVariable String packageKey, @RequestBody DemoEventInput input
    ) {
        if (!(gateway instanceof FakeCarrierGateway fake)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Demo kargo olayı yalnız demo sağlayıcıda kullanılabilir.");
        }
        TrackingStatus status;
        try {
            status = TrackingStatus.valueOf(input.status() == null ? "" : input.status().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Geçersiz kargo durumu.");
        }
        var signed = fake.signedEvent("demo-" + UUID.randomUUID(), shipments.carrierShipmentIdOf(orderKey, packageKey),
            status, OffsetDateTime.now(), input.location());
        var event = fake.verifyAndParseTracking(signed.body(), signed.headers());
        tracking.process(fake.providerId(), event, "DEMO", CarrierTrackingService.sha256(signed.body()));
        return shipments.view(orderKey);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> domain(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode())
            .body(Map.of("error", error.getReason() == null ? "İşlem yapılamadı." : error.getReason()));
    }

    @ExceptionHandler(CarrierWebhookException.class)
    ResponseEntity<Map<String, String>> webhook(CarrierWebhookException error) {
        return ResponseEntity.status(error.status()).body(Map.of("error", error.getMessage()));
    }
}
