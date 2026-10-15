package com.harf29.commerce.webvitals;

import com.harf29.commerce.security.ClientAddressResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Field web vitals. The ingest endpoint is unauthenticated (anonymous beacons from the storefront BFF)
 * and therefore strict: bounded body, allowlisted values, in-memory rate limit, no storage of anything
 * but histogram counters. Reading is ADMIN/MANAGEMENT only.
 */
@RestController
public class WebVitalsController {
    private final WebVitalsService service;
    private final WebVitalsProperties properties;
    private final WebVitalsRateLimiter limiter;
    private final ClientAddressResolver clientAddresses;
    private final ObjectMapper json;

    public WebVitalsController(
        WebVitalsService service, WebVitalsProperties properties, WebVitalsRateLimiter limiter,
        ClientAddressResolver clientAddresses, ObjectMapper json
    ) {
        this.service = service;
        this.properties = properties;
        this.limiter = limiter;
        this.clientAddresses = clientAddresses;
        this.json = json;
    }

    /**
     * The body is read by hand (not bound) so the size limit also holds for chunked uploads and
     * unknown fields can be rejected. Accepts any content type: navigator.sendBeacon with a string
     * body sends text/plain.
     */
    @PostMapping("/api/v1/telemetry/web-vitals")
    public ResponseEntity<?> ingest(HttpServletRequest request) throws IOException {
        if (!properties.isEnabled()) return ResponseEntity.noContent().build();

        long retryAfter = limiter.tryAcquire(clientAddresses.resolve(request));
        if (retryAfter > 0) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", Long.toString(retryAfter))
                .cacheControl(CacheControl.noStore()).body(Map.of("error", "Çok fazla istek."));
        }
        int limit = properties.getMaxBodyBytes();
        if (request.getContentLengthLong() > limit) return tooLarge();
        byte[] body = request.getInputStream().readNBytes(limit + 1);
        if (body.length > limit) return tooLarge();

        WebVitalsService.Batch batch;
        try {
            JsonNode root = json.readTree(body);
            batch = service.parse(root);
        } catch (JacksonException | WebVitalsService.InvalidPayloadException invalid) {
            String message = invalid instanceof WebVitalsService.InvalidPayloadException ? invalid.getMessage() : "Geçersiz JSON.";
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(Map.of("error", message));
        }
        service.record(batch);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static ResponseEntity<Map<String, String>> tooLarge() {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).cacheControl(CacheControl.noStore())
            .body(Map.of("error", "Gövde çok büyük."));
    }

    @GetMapping("/api/v1/admin/analytics/web-vitals")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT')")
    public ResponseEntity<?> summary(@RequestParam(defaultValue = "24h") String window) {
        if (!window.equals("24h") && !window.equals("7d")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Pencere 24h veya 7d olmalı."));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.summary(window));
    }
}
