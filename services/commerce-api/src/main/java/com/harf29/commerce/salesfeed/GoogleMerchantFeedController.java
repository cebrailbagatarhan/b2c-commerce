package com.harf29.commerce.salesfeed;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Optional;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

@RestController
public class GoogleMerchantFeedController {
    private final GoogleMerchantFeedService service;
    private final FeedProperties properties;

    public GoogleMerchantFeedController(GoogleMerchantFeedService service, FeedProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    /**
     * Public feed. 404 while the feature is off (indistinguishable from a missing route); 403 when a token is
     * configured and the query parameter does not match; 503 only when no feed could ever be built.
     */
    @GetMapping(value = "/api/v1/catalog/feeds/google-merchant.xml", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<byte[]> feed(@RequestParam(required = false) String token, WebRequest request) {
        if (!service.active()) return ResponseEntity.notFound().build();
        String required = properties.getGoogleMerchantToken();
        if (!required.isEmpty() && !tokenMatches(required, token)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore()).build();
        }
        Optional<FeedResult> feed;
        try {
            feed = service.current();
        } catch (RuntimeException error) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore()).build();
        }
        if (feed.isEmpty()) return ResponseEntity.notFound().build();
        FeedResult result = feed.get();
        String etag = "\"" + result.etag() + "\"";
        if (request.checkNotModified(etag)) return null;
        CacheControl cache = required.isEmpty()
            ? CacheControl.maxAge(Duration.ofSeconds(properties.getCacheSeconds())).cachePublic()
            : CacheControl.maxAge(Duration.ofSeconds(properties.getCacheSeconds())).cachePrivate();
        return ResponseEntity.ok()
            .contentType(new MediaType("application", "xml", StandardCharsets.UTF_8))
            .cacheControl(cache)
            .eTag(etag)
            .header("X-Robots-Tag", "noindex, nofollow")
            .body(result.xml());
    }

    @GetMapping("/api/v1/admin/feeds/google-merchant")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    public GoogleMerchantFeedService.Status status() {
        return service.status();
    }

    private static boolean tokenMatches(String expected, String given) {
        if (given == null) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), given.getBytes(StandardCharsets.UTF_8));
    }
}
