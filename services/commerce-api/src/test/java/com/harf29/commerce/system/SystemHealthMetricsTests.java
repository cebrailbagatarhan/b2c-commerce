package com.harf29.commerce.system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SystemHealthMetricsTests {
    private static SystemHealthService.Check check(String key, SystemHealthService.Level level, Map<String, Long> metrics) {
        return new SystemHealthService.Check(key, key, level, metrics, "", "/");
    }

    private static MeterRegistry bind(List<SystemHealthService.Check> checks) {
        SystemHealthService service = mock(SystemHealthService.class);
        when(service.cached()).thenReturn(new SystemHealthService.Report(
            SystemHealthService.Level.ok, OffsetDateTime.now(), checks, List.of()));
        MeterRegistry registry = new SimpleMeterRegistry();
        new SystemHealthMetrics(service).bindTo(registry);
        return registry;
    }

    @Test
    void everyAlertRuleSourceGaugeIsRegisteredWithAFixedLabelSet() {
        MeterRegistry registry = bind(List.of());
        // Gauges the Prometheus alert rules (infra/observability/alerts.yml) rely on.
        Map<String, List<String>> required = Map.of(
            "order_export", List.of("pending", "dead", "oldest", "connected"),
            "invoice_documents", List.of("pending", "dead", "oldest", "connected"),
            "carrier_shipments", List.of("pending", "dead", "oldest", "connected"),
            "notification_outbox", List.of("pending", "retry", "dead", "unknown", "oldest"),
            "payment_reconciliation", List.of("open", "dead", "oldest"),
            "catalog_sync", List.of("failed24h", "stuck", "since_success"),
            "catalog_anomalies", List.of("critical", "oldest"),
            "refunds", List.of("attention"));
        required.forEach((check, metrics) -> {
            assertThat(registry.find("commerce.system.health.status").tag("check", check).gauge()).as(check).isNotNull();
            for (String metric : metrics) {
                assertThat(registry.find("commerce.system.backlog").tag("check", check).tag("metric", metric).gauge())
                    .as(check + "/" + metric).isNotNull();
            }
        });
        // Only check/metric labels: no ids, emails or free text can become a label.
        registry.find("commerce.system.backlog").gauges().forEach(g ->
            assertThat(g.getId().getTags().stream().map(t -> t.getKey())).containsExactlyInAnyOrder("check", "metric"));
    }

    @Test
    void gaugesReadTheCachedReportAndAreNaNForUnreportedMetrics() {
        MeterRegistry registry = bind(List.of(
            check("catalog_anomalies", SystemHealthService.Level.critical, Map.of("critical", 3L, "warning", 1L, "oldest", 900L))));
        assertThat(registry.find("commerce.system.health.status").tag("check", "catalog_anomalies").gauge().value()).isEqualTo(2.0);
        assertThat(registry.find("commerce.system.backlog").tag("check", "catalog_anomalies").tag("metric", "critical").gauge().value()).isEqualTo(3.0);
        assertThat(registry.find("commerce.system.backlog").tag("check", "order_export").tag("metric", "dead").gauge().value()).isNaN();
    }

    @Test
    void aFailingHealthQueryYieldsNaNInsteadOfBreakingTheScrape() {
        SystemHealthService service = mock(SystemHealthService.class);
        when(service.cached()).thenThrow(new IllegalStateException("db down"));
        MeterRegistry registry = new SimpleMeterRegistry();
        new SystemHealthMetrics(service).bindTo(registry);
        assertThat(registry.find("commerce.system.backlog").tag("check", "order_export").tag("metric", "dead").gauge().value()).isNaN();
    }
}
