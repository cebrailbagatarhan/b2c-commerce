package com.harf29.commerce.webvitals;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class WebVitalsService {
    public record Sample(String metric, String route, int bucket) {}

    public record Batch(String device, List<Sample> samples) {}

    public record Threshold(String metric, String unit, double good, double poor) {}

    public record Row(
        String route, String metric, String device, long samples, Double p75, String rating,
        long good, long needsImprovement, long poor, boolean lowSample
    ) {}

    public record Summary(
        String window, OffsetDateTime from, OffsetDateTime generatedAt, int minReliableSamples,
        List<Threshold> thresholds, List<Row> rows
    ) {}

    /** Invalid ingest payload; the message is safe to return and never echoes request values. */
    public static class InvalidPayloadException extends RuntimeException {
        public InvalidPayloadException(String message) {
            super(message);
        }
    }

    private static final Set<String> ROOT_KEYS = Set.of("device", "samples");
    private static final Set<String> SAMPLE_KEYS = Set.of("name", "value", "rating", "route", "navigationType");

    private final JdbcTemplate jdbc;
    private final WebVitalsProperties properties;

    public WebVitalsService(JdbcTemplate jdbc, WebVitalsProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    // ---- ingest ----------------------------------------------------------

    /** Strict validation: unknown keys, unknown names/routes/devices, non-numeric or out-of-range values are rejected. */
    public Batch parse(JsonNode root) {
        if (root == null || !root.isObject()) throw new InvalidPayloadException("Geçersiz gövde.");
        rejectUnknownKeys(root, ROOT_KEYS);
        String device = text(root, "device");
        if (!WebVitalsRules.DEVICES.contains(device)) throw new InvalidPayloadException("Geçersiz cihaz sınıfı.");
        JsonNode samples = root.get("samples");
        if (samples == null || !samples.isArray() || samples.isEmpty()) throw new InvalidPayloadException("Örnek listesi gerekli.");
        if (samples.size() > properties.getMaxSamplesPerRequest()) throw new InvalidPayloadException("Çok fazla örnek.");

        List<Sample> out = new ArrayList<>(samples.size());
        for (JsonNode node : samples) {
            if (!node.isObject()) throw new InvalidPayloadException("Geçersiz örnek.");
            rejectUnknownKeys(node, SAMPLE_KEYS);
            WebVitalsRules.Metric metric = WebVitalsRules.METRICS.get(text(node, "name"));
            if (metric == null) throw new InvalidPayloadException("Geçersiz metrik.");
            if (!WebVitalsRules.RATINGS.contains(text(node, "rating"))) throw new InvalidPayloadException("Geçersiz derece.");
            if (!WebVitalsRules.NAVIGATION_TYPES.contains(text(node, "navigationType"))) throw new InvalidPayloadException("Geçersiz gezinme türü.");
            String route = text(node, "route");
            if (!WebVitalsRules.ROUTES.contains(route)) throw new InvalidPayloadException("Geçersiz rota.");
            JsonNode valueNode = node.get("value");
            if (valueNode == null || !valueNode.isNumber()) throw new InvalidPayloadException("Geçersiz değer.");
            double value = valueNode.asDouble();
            if (!Double.isFinite(value) || value < 0 || value > metric.max()) throw new InvalidPayloadException("Değer aralık dışında.");
            // The client's rating is validated but not trusted: the bucket (hence the rating) comes from the value.
            out.add(new Sample(metric.name(), route, metric.bucketOf(value)));
        }
        return new Batch(device, List.copyOf(out));
    }

    private static void rejectUnknownKeys(JsonNode node, Set<String> allowed) {
        for (String name : node.propertyNames()) {
            if (!allowed.contains(name)) throw new InvalidPayloadException("Bilinmeyen alan.");
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isString()) throw new InvalidPayloadException("Eksik veya geçersiz alan.");
        String text = value.asString();
        if (text.length() > 64) throw new InvalidPayloadException("Alan çok uzun.");
        return text;
    }

    /** Adds the batch to the current UTC hour. Counter upserts, so concurrent beacons never lose samples. */
    @Transactional
    public void record(Batch batch) {
        Map<List<Object>, Integer> counts = new LinkedHashMap<>();
        for (Sample s : batch.samples()) {
            counts.merge(List.of(s.route(), s.metric(), s.bucket()), 1, Integer::sum);
        }
        List<Object[]> args = new ArrayList<>();
        counts.forEach((key, count) -> args.add(new Object[] {key.get(0), key.get(1), batch.device(), key.get(2), count}));
        // Fixed key order across requests avoids deadlocks between concurrent multi-row upserts.
        args.sort(Comparator.<Object[], String>comparing(a -> (String) a[0])
            .thenComparing(a -> (String) a[1]).thenComparing(a -> (Integer) a[3]));
        jdbc.batchUpdate("""
            insert into web_vitals_hourly(bucket_hour, route, metric, device, bucket, samples)
            values (date_trunc('hour', now(), 'UTC'), ?, ?, ?, ?, ?)
            on conflict (bucket_hour, route, metric, device, bucket)
            do update set samples = web_vitals_hourly.samples + excluded.samples
            """, args);
    }

    // ---- admin read ------------------------------------------------------

    /** @param window "24h" or "7d" (whole UTC hours, current partial hour included) */
    @Transactional(readOnly = true)
    public Summary summary(String window) {
        int hours = switch (window) {
            case "24h" -> 24;
            case "7d" -> 168;
            default -> throw new IllegalArgumentException("window");
        };
        record Key(String route, String metric, String device) {}
        Map<Key, long[]> histograms = new HashMap<>();
        jdbc.query("""
            select route, metric, device, bucket, sum(samples) as samples
            from web_vitals_hourly
            where bucket_hour >= date_trunc('hour', now(), 'UTC') - ((? - 1) * interval '1 hour')
            group by route, metric, device, bucket
            """, rs -> {
                WebVitalsRules.Metric metric = WebVitalsRules.METRICS.get(rs.getString("metric"));
                int bucket = rs.getInt("bucket");
                if (metric == null || bucket >= metric.bucketCount()) return;
                long[] counts = histograms.computeIfAbsent(
                    new Key(rs.getString("route"), metric.name(), rs.getString("device")), k -> new long[metric.bucketCount()]);
                counts[bucket] += rs.getLong("samples");
            }, hours);

        List<Row> rows = new ArrayList<>();
        histograms.forEach((key, counts) -> {
            WebVitalsRules.Metric metric = WebVitalsRules.METRICS.get(key.metric());
            long total = 0;
            for (long c : counts) total += c;
            Double p75 = WebVitalsRules.p75(metric, counts);
            long[] ratings = WebVitalsRules.ratingCounts(metric, counts);
            rows.add(new Row(key.route(), key.metric(), key.device(), total,
                p75 == null ? null : round(metric, p75), p75 == null ? null : metric.rating(p75),
                ratings[0], ratings[1], ratings[2], total < WebVitalsRules.MIN_RELIABLE_SAMPLES));
        });
        rows.sort(Comparator.comparing(Row::route)
            .thenComparingInt(r -> WebVitalsRules.METRIC_ORDER.indexOf(r.metric()))
            .thenComparing(Row::device, Comparator.reverseOrder())); // mobile before desktop

        OffsetDateTime now = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        List<Threshold> thresholds = WebVitalsRules.METRIC_ORDER.stream().map(name -> {
            WebVitalsRules.Metric m = WebVitalsRules.METRICS.get(name);
            return new Threshold(m.name(), m.unit(), m.good(), m.poor());
        }).toList();
        return new Summary(window, now.truncatedTo(java.time.temporal.ChronoUnit.HOURS).minusHours(hours - 1L), now,
            WebVitalsRules.MIN_RELIABLE_SAMPLES, thresholds, List.copyOf(rows));
    }

    private static double round(WebVitalsRules.Metric metric, double value) {
        double scale = "ms".equals(metric.unit()) ? 1 : 1000;
        return Math.round(value * scale) / scale;
    }

    // ---- retention -------------------------------------------------------

    @Transactional
    public int purgeOlderThanDays(int days) {
        return jdbc.update("delete from web_vitals_hourly where bucket_hour < now() - (? * interval '1 day')", Math.max(1, days));
    }
}
