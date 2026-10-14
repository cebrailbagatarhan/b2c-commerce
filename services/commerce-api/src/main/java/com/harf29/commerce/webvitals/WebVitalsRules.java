package com.harf29.commerce.webvitals;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fixed vocabulary of the web-vitals pipeline: metrics, histogram bucket edges, Google's rating
 * thresholds, the route-template allowlist and the p75 computation. Everything the ingest endpoint
 * accepts is checked against these constants, so request data can never create new rows
 * dimensions (bounded cardinality) or smuggle URLs and identifiers into the table.
 */
public final class WebVitalsRules {
    private WebVitalsRules() {}

    /** Google's thresholds (web.dev/articles/vitals): value <= good is "good", value > poor is "poor". */
    public record Metric(String name, String unit, double good, double poor, double max, double[] edges) {
        /** Bucket index: the first edge the value does not exceed; the last index is the overflow bucket. */
        public int bucketOf(double value) {
            for (int i = 0; i < edges.length; i++) {
                if (value <= edges[i]) return i;
            }
            return edges.length;
        }

        public int bucketCount() {
            return edges.length + 1;
        }

        public String rating(double value) {
            return value > poor ? "poor" : value > good ? "needs-improvement" : "good";
        }
    }

    // Edges include both thresholds, so every bucket is entirely good / needs-improvement / poor.
    private static final Metric LCP = new Metric("LCP", "ms", 2500, 4000, 60_000,
        new double[] {500, 1000, 1500, 2000, 2500, 3000, 3500, 4000, 5000, 6000, 8000, 10_000, 15_000, 30_000});
    private static final Metric INP = new Metric("INP", "ms", 200, 500, 60_000,
        new double[] {50, 100, 150, 200, 250, 300, 400, 500, 750, 1000, 2000, 5000});
    private static final Metric CLS = new Metric("CLS", "", 0.1, 0.25, 10,
        new double[] {0.01, 0.025, 0.05, 0.075, 0.1, 0.15, 0.2, 0.25, 0.3, 0.4, 0.5, 0.75, 1, 2, 5});
    private static final Metric TTFB = new Metric("TTFB", "ms", 800, 1800, 60_000,
        new double[] {100, 200, 300, 400, 600, 800, 1000, 1200, 1500, 1800, 2500, 3000, 5000, 10_000});
    private static final Metric FCP = new Metric("FCP", "ms", 1800, 3000, 60_000,
        new double[] {500, 1000, 1500, 1800, 2000, 2500, 3000, 4000, 5000, 8000, 10_000, 20_000});

    public static final Map<String, Metric> METRICS = Map.of(
        "LCP", LCP, "INP", INP, "CLS", CLS, "TTFB", TTFB, "FCP", FCP);
    /** Display order. */
    public static final List<String> METRIC_ORDER = List.of("LCP", "INP", "CLS", "TTFB", "FCP");

    public static final Set<String> DEVICES = Set.of("mobile", "desktop");
    public static final Set<String> RATINGS = Set.of("good", "needs-improvement", "poor");
    public static final Set<String> NAVIGATION_TYPES = Set.of(
        "navigate", "reload", "back-forward", "back-forward-cache", "prerender", "restore", "soft-navigation");

    /**
     * Route templates of the storefront (Next.js app router paths with dynamic segments in brackets).
     * Anything else is rejected rather than stored, which keeps the dimension bounded.
     */
    public static final Set<String> ROUTES = Set.of(
        "/", "/kategori/[slug]", "/urun/[slug]", "/arama", "/firsatlar", "/firsatlar/[slug]", "/karsilastir",
        "/sepet", "/odeme", "/odeme/sonuc", "/hesabim", "/hesabim/siparis/[orderKey]", "/hesap/giris",
        "/siparis-takip", "/yardim", "/k");

    /** Below this many samples a p75 is flagged as unreliable in the admin view. */
    public static final int MIN_RELIABLE_SAMPLES = 30;

    /**
     * 75th percentile from histogram counts (one count per bucket). Linear interpolation inside the
     * bucket holding the rank; the overflow bucket reports its lower edge (a lower bound). Returns
     * null when there are no samples.
     */
    public static Double p75(Metric metric, long[] counts) {
        long total = 0;
        for (long c : counts) total += c;
        if (total == 0) return null;
        double rank = 0.75 * total;
        long before = 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == 0) continue;
            if (before + counts[i] >= rank) {
                double lower = i == 0 ? 0 : metric.edges()[i - 1];
                if (i >= metric.edges().length) return lower;
                double upper = metric.edges()[i];
                return lower + (upper - lower) * ((rank - before) / counts[i]);
            }
            before += counts[i];
        }
        return metric.edges()[metric.edges().length - 1];
    }

    /** Samples whose value is in the "good" / "needs-improvement" / "poor" range, in that order. */
    public static long[] ratingCounts(Metric metric, long[] counts) {
        long[] out = new long[3];
        for (int i = 0; i < counts.length; i++) {
            // A bucket's upper edge decides: edges include both thresholds so the whole bucket shares a rating.
            double upper = i < metric.edges().length ? metric.edges()[i] : Double.POSITIVE_INFINITY;
            int slot = upper > metric.poor() ? 2 : upper > metric.good() ? 1 : 0;
            out[slot] += counts[i];
        }
        return out;
    }
}
