package com.harf29.commerce.webvitals;

import java.time.Clock;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * In-memory fixed-window limiter for the unauthenticated ingest endpoint: a per-client cap and a
 * global cap, both per minute and per API instance. It is deliberately not database-backed (a row
 * update per beacon would cost more than the beacon is worth). Client addresses live only in this map
 * for at most two minutes and are never logged or stored. With several API instances the effective
 * limits are multiplied by the instance count.
 */
@Component
public class WebVitalsRateLimiter {
    private static final long WINDOW_MILLIS = 60_000;
    private static final int MAX_TRACKED_CLIENTS = 20_000;

    private final WebVitalsProperties properties;
    private final Clock clock;
    private final Map<String, Window> clients = new ConcurrentHashMap<>();
    private Window global = new Window(0);

    @Autowired
    public WebVitalsRateLimiter(WebVitalsProperties properties) {
        this(properties, Clock.systemUTC());
    }

    WebVitalsRateLimiter(WebVitalsProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    /** @return 0 when the request may proceed, otherwise the seconds to wait (Retry-After). */
    public long tryAcquire(String clientAddress) {
        long now = clock.millis();
        long windowStart = now - (now % WINDOW_MILLIS);
        long retryAfter = Math.max(1, (windowStart + WINDOW_MILLIS - now + 999) / 1000);

        synchronized (this) {
            if (global.start != windowStart) global = new Window(windowStart);
            if (global.count >= properties.getMaxRequestsPerMinuteGlobal()) return retryAfter;
            if (clients.size() > MAX_TRACKED_CLIENTS) evictOldWindows(windowStart);
            if (clients.size() > MAX_TRACKED_CLIENTS) return retryAfter; // flood of distinct addresses

            Window window = clients.compute(clientAddress, (key, current) ->
                current == null || current.start != windowStart ? new Window(windowStart) : current);
            if (window.count >= properties.getMaxRequestsPerMinutePerClient()) return retryAfter;
            window.count++;
            global.count++;
            return 0;
        }
    }

    private void evictOldWindows(long currentStart) {
        Iterator<Map.Entry<String, Window>> it = clients.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().start < currentStart) it.remove();
        }
    }

    private static final class Window {
        final long start;
        int count;

        Window(long start) {
            this.start = start;
        }
    }
}
