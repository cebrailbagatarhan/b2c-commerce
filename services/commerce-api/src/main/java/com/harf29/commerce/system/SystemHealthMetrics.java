package com.harf29.commerce.system;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Backlog gauges for Prometheus. Label cardinality is fixed: {@code check} is one of a fixed
 * set of check keys and {@code metric} one of a handful of counter names. No ids, emails or
 * payload values ever become labels.
 */
@Component
public class SystemHealthMetrics implements MeterBinder {
    private final SystemHealthService service;

    public SystemHealthMetrics(SystemHealthService service) {
        this.service = service;
    }

    /**
     * Fixed catalogue of {@code check -> metric keys} that become gauges. Keys must match
     * {@link SystemHealthService.Check#metrics()} exactly; a metric that a check does not report
     * stays NaN (and Prometheus drops it), so a typo here is caught by SystemHealthMetricsTests.
     * Alert rules in infra/observability reference only names listed here.
     */
    static final Map<String, List<String>> CATALOGUE = catalogue();

    private static Map<String, List<String>> catalogue() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("durable_jobs", List.of("ready", "running", "dead", "oldest"));
        map.put("catalog_sync", List.of("failed24h", "stuck", "since_success"));
        map.put("search_outbox", List.of("ready", "running", "dead", "oldest"));
        map.put("notification_outbox", List.of("pending", "retry", "dead", "unknown", "oldest"));
        map.put("stock_alert_events", List.of("ready", "dead", "oldest"));
        map.put("price_alert_events", List.of("ready", "dead", "oldest"));
        map.put("reservation_expiry", List.of("overdue", "oldest"));
        map.put("payment_reconciliation", List.of("open", "dead", "oldest"));
        map.put("order_export", List.of("pending", "running", "dead", "oldest", "connected"));
        map.put("carrier_shipments", List.of("pending", "running", "dead", "oldest", "connected"));
        map.put("catalog_anomalies", List.of("critical", "warning", "oldest"));
        map.put("refunds", List.of("open", "attention", "oldest"));
        map.put("approvals", List.of("pending", "stale", "oldest"));
        map.put("invoice_documents", List.of("pending", "running", "dead", "oldest", "connected"));
        return Map.copyOf(map);
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        CATALOGUE.forEach((check, metrics) -> {
            Gauge.builder("commerce.system.health.status", service, s -> value(s, check, null))
                .description("0=ok, 1=warning, 2=critical")
                .tag("check", check).register(registry);
            for (String metric : metrics) {
                Gauge.builder("commerce.system.backlog", service, s -> value(s, check, metric))
                    .description("Queue size or age (oldest*, since_success in seconds) by check")
                    .tag("check", check).tag("metric", metric).register(registry);
            }
        });
    }

    private static double value(SystemHealthService service, String check, String metric) {
        try {
            for (SystemHealthService.Check c : service.cached().checks()) {
                if (!c.key().equals(check)) continue;
                if (metric == null) return c.status().ordinal();
                Long v = c.metrics().get(metric);
                return v == null ? Double.NaN : v.doubleValue();
            }
        } catch (RuntimeException e) {
            return Double.NaN;
        }
        return Double.NaN;
    }
}
