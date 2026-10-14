package com.harf29.commerce.system;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.stereotype.Component;

/**
 * Backlog gauges for Prometheus. Label cardinality is fixed: {@code check} is one of eight
 * constant keys and {@code metric} one of a handful of counter names. No ids, emails or
 * payload values ever become labels.
 */
@Component
public class SystemHealthMetrics implements MeterBinder {
    private final SystemHealthService service;

    public SystemHealthMetrics(SystemHealthService service) {
        this.service = service;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        for (String check : new String[] {
            "durable_jobs", "catalog_sync", "search_outbox", "notification_outbox",
            "stock_alert_events", "price_alert_events", "reservation_expiry", "payment_reconciliation", "order_export", "carrier_shipments"
        }) {
            Gauge.builder("commerce.system.health.status", service, s -> value(s, check, null))
                .description("0=ok, 1=warning, 2=critical")
                .tag("check", check).register(registry);
            for (String metric : new String[] {
                "ready", "running", "dead", "pending", "retry", "open", "overdue", "oldest", "failed24h", "stuck", "unknown"
            }) {
                if (!has(check, metric)) continue;
                Gauge.builder("commerce.system.backlog", service, s -> value(s, check, metric))
                    .description("Queue size or age (oldest* in seconds) by check")
                    .tag("check", check).tag("metric", metric).register(registry);
            }
        }
    }

    private static boolean has(String check, String metric) {
        return switch (check) {
            case "durable_jobs", "search_outbox" -> metric.equals("ready") || metric.equals("running") || metric.equals("dead") || metric.equals("oldest");
            case "notification_outbox" -> metric.equals("pending") || metric.equals("retry") || metric.equals("dead") || metric.equals("unknown") || metric.equals("oldest");
            case "stock_alert_events", "price_alert_events" -> metric.equals("ready") || metric.equals("dead") || metric.equals("oldest");
            case "reservation_expiry" -> metric.equals("overdue") || metric.equals("oldest");
            case "payment_reconciliation" -> metric.equals("open") || metric.equals("dead") || metric.equals("oldest");
            case "order_export", "carrier_shipments" -> metric.equals("pending") || metric.equals("running") || metric.equals("dead") || metric.equals("oldest");
            case "catalog_sync" -> metric.equals("failed24h") || metric.equals("stuck");
            default -> false;
        };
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
