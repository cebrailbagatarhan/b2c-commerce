package com.harf29.commerce.salesfeed;

import com.harf29.commerce.pricing.PricingProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Builds the feed from the local catalog projection (never from the ERP) and keeps the rendered result in
 * memory for {@code feed.cache-seconds}. Rebuilds are single-flight; if a rebuild fails the last good feed is
 * served instead of an error.
 */
@Service
public class GoogleMerchantFeedService {
    private static final Logger log = LoggerFactory.getLogger(GoogleMerchantFeedService.class);

    private final FeedRepository repository;
    private final FeedProperties properties;
    private final PricingProperties pricing;
    private final Clock clock;
    private volatile FeedResult cached;

    public GoogleMerchantFeedService(FeedRepository repository, FeedProperties properties, PricingProperties pricing) {
        this.repository = repository;
        this.properties = properties;
        this.pricing = pricing;
        this.clock = Clock.systemUTC();
    }

    public boolean active() { return properties.isGoogleMerchantActive(); }

    /** Current feed or empty when the feature is off. Throws only when no feed was ever built successfully. */
    public Optional<FeedResult> current() {
        if (!active()) return Optional.empty();
        FeedResult snapshot = cached;
        if (snapshot != null && fresh(snapshot)) return Optional.of(snapshot);
        synchronized (this) {
            snapshot = cached;
            if (snapshot != null && fresh(snapshot)) return Optional.of(snapshot);
            try {
                FeedResult built = GoogleMerchantFeedBuilder.build(repository.rows(), config(), Instant.now(clock));
                cached = built;
                return Optional.of(built);
            } catch (RuntimeException error) {
                if (snapshot != null) {
                    log.warn("Google Merchant feed rebuild failed; serving previous feed", error);
                    return Optional.of(snapshot);
                }
                throw error;
            }
        }
    }

    /** Test hook: drop the in-memory feed. */
    public void invalidate() { cached = null; }

    private boolean fresh(FeedResult snapshot) {
        return Duration.between(snapshot.generatedAt(), Instant.now(clock)).getSeconds() < properties.getCacheSeconds();
    }

    private GoogleMerchantFeedBuilder.Config config() {
        return new GoogleMerchantFeedBuilder.Config(
            properties.resolvedBaseUrl(), properties.getStoreName(), properties.getMaxItems(),
            pricing.getShippingGross(), pricing.getFreeShippingThreshold());
    }

    public Status status() {
        boolean enabled = properties.isGoogleMerchantEnabled();
        boolean baseUrl = properties.resolvedBaseUrl() != null;
        boolean tokenRequired = !properties.getGoogleMerchantToken().isEmpty();
        if (!enabled || !baseUrl) {
            return new Status(enabled, baseUrl, false, tokenRequired, properties.getCacheSeconds(), null, 0, 0, 0, false,
                java.util.Map.of(), java.util.Map.of(), null);
        }
        try {
            FeedResult feed = current().orElseThrow();
            return new Status(true, true, true, tokenRequired, properties.getCacheSeconds(), feed.generatedAt(),
                feed.itemCount(), feed.excludedCount(), feed.totalCandidates(), feed.truncated(),
                feed.excluded(), feed.warnings(), null);
        } catch (RuntimeException error) {
            return new Status(true, true, true, tokenRequired, properties.getCacheSeconds(), null, 0, 0, 0, false,
                java.util.Map.of(), java.util.Map.of(), "BUILD_FAILED");
        }
    }

    /** Admin view; never contains the token or the base URL. */
    public record Status(
        boolean enabled,
        boolean baseUrlConfigured,
        boolean active,
        boolean tokenRequired,
        int cacheSeconds,
        Instant generatedAt,
        int itemCount,
        int excludedCount,
        int totalCandidates,
        boolean truncated,
        java.util.Map<String, Integer> excluded,
        java.util.Map<String, Integer> warnings,
        String error
    ) {}
}
