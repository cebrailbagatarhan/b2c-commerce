package com.harf29.commerce.webvitals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class WebVitalsUnitTests {
    private final ObjectMapper json = new ObjectMapper();
    private final WebVitalsService service = new WebVitalsService(null, new WebVitalsProperties());

    // ---- rules -----------------------------------------------------------

    @Test
    void bucketEdgesIncludeGoogleThresholdsSoRatingsAreExact() {
        for (WebVitalsRules.Metric metric : WebVitalsRules.METRICS.values()) {
            assertThat(metric.edges()).as(metric.name()).contains(metric.good(), metric.poor());
            assertThat(metric.edges()).isSorted();
            assertThat(metric.bucketCount()).isLessThanOrEqualTo(32); // V40 bucket check
            // Every bucket's rating (from its upper edge) agrees with the rating of any value inside it.
            long[] one = new long[metric.bucketCount()];
            for (int i = 0; i < one.length; i++) {
                double lower = i == 0 ? 0 : metric.edges()[i - 1];
                double upper = i < metric.edges().length ? metric.edges()[i] : metric.max();
                double inside = lower + (upper - lower) * 0.5;
                one[i] = 1;
                long[] ratings = WebVitalsRules.ratingCounts(metric, one);
                String expected = metric.rating(inside);
                int slot = ratings[0] == 1 ? 0 : ratings[1] == 1 ? 1 : 2;
                assertThat(new String[] {"good", "needs-improvement", "poor"}[slot]).as(metric.name() + " bucket " + i).isEqualTo(expected);
                one[i] = 0;
            }
        }
    }

    @Test
    void valuesOnTheThresholdBelongToTheBetterRatingLikeWebVitalsDoes() {
        WebVitalsRules.Metric lcp = WebVitalsRules.METRICS.get("LCP");
        assertThat(lcp.rating(2500)).isEqualTo("good");
        assertThat(lcp.rating(2500.1)).isEqualTo("needs-improvement");
        assertThat(lcp.rating(4000)).isEqualTo("needs-improvement");
        assertThat(lcp.rating(4000.1)).isEqualTo("poor");
        assertThat(lcp.bucketOf(2500)).isEqualTo(4);
        assertThat(lcp.bucketOf(2500.1)).isEqualTo(5);
        assertThat(lcp.bucketOf(31_000)).isEqualTo(lcp.edges().length); // overflow bucket
        WebVitalsRules.Metric cls = WebVitalsRules.METRICS.get("CLS");
        assertThat(cls.rating(0.1)).isEqualTo("good");
        assertThat(cls.rating(0.25)).isEqualTo("needs-improvement");
        assertThat(cls.rating(0.26)).isEqualTo("poor");
    }

    @Test
    void p75InterpolatesInsideTheBucketHoldingTheRank() {
        WebVitalsRules.Metric lcp = WebVitalsRules.METRICS.get("LCP");
        assertThat(WebVitalsRules.p75(lcp, new long[lcp.bucketCount()])).isNull();

        // 100 samples: 60 in (0,500], 40 in (2000,2500]. Rank 75 -> 15th of 40 in the second bucket.
        long[] counts = new long[lcp.bucketCount()];
        counts[0] = 60;
        counts[4] = 40;
        assertThat(WebVitalsRules.p75(lcp, counts)).isCloseTo(2000 + 500 * (15.0 / 40.0), org.assertj.core.data.Offset.offset(0.001));

        // Everything in one bucket: p75 sits at 75% of that bucket.
        long[] single = new long[lcp.bucketCount()];
        single[2] = 8; // (1000,1500]
        assertThat(WebVitalsRules.p75(lcp, single)).isCloseTo(1375, org.assertj.core.data.Offset.offset(0.001));

        // Overflow bucket reports its lower edge (a lower bound), never infinity.
        long[] slow = new long[lcp.bucketCount()];
        slow[lcp.edges().length] = 10;
        assertThat(WebVitalsRules.p75(lcp, slow)).isEqualTo(30_000.0);
    }

    // ---- payload validation ---------------------------------------------

    private static String sample(String name, String value, String route) {
        return "{\"name\":\"" + name + "\",\"value\":" + value + ",\"rating\":\"good\",\"route\":\"" + route
            + "\",\"navigationType\":\"navigate\"}";
    }

    private static String body(String device, String... samples) {
        return "{\"device\":\"" + device + "\",\"samples\":[" + String.join(",", samples) + "]}";
    }

    @Test
    void acceptsAValidBatchAndDerivesBucketsFromValuesNotFromTheClientRating() throws Exception {
        WebVitalsService.Batch batch = service.parse(json.readTree(body("mobile",
            sample("LCP", "2400.5", "/urun/[slug]"),
            "{\"name\":\"INP\",\"value\":520,\"rating\":\"good\",\"route\":\"/\",\"navigationType\":\"back-forward-cache\"}")));
        assertThat(batch.device()).isEqualTo("mobile");
        assertThat(batch.samples()).hasSize(2);
        assertThat(batch.samples().get(0)).isEqualTo(new WebVitalsService.Sample("LCP", "/urun/[slug]", 4));
        // The client claimed "good" for 520 ms INP; the stored bucket is the "poor" one.
        WebVitalsRules.Metric inp = WebVitalsRules.METRICS.get("INP");
        assertThat(batch.samples().get(1).bucket()).isEqualTo(inp.bucketOf(520)).isGreaterThan(inp.bucketOf(500));
    }

    @Test
    void rejectsEverythingOutsideTheFixedVocabulary() throws Exception {
        String[] invalid = {
            "[]", "\"x\"", "{}",
            body("tablet", sample("LCP", "1000", "/")),
            body("mobile"),
            body("mobile", sample("FID", "10", "/")),
            body("mobile", sample("LCP", "1000", "/urun/daily-grid-defter")),   // concrete URL, not a template
            body("mobile", sample("LCP", "1000", "/urun/[slug]?utm=x")),        // query string
            body("mobile", sample("LCP", "1000", "https://example.test/")),
            body("mobile", sample("LCP", "-1", "/")),
            body("mobile", sample("LCP", "60001", "/")),
            body("mobile", sample("CLS", "10.5", "/")),
            body("mobile", sample("LCP", "\"1000\"", "/")),                     // numeric string
            body("mobile", sample("LCP", "null", "/")),
            "{\"device\":\"mobile\",\"user\":\"a@b.c\",\"samples\":[" + sample("LCP", "1", "/") + "]}",
            "{\"device\":\"mobile\",\"samples\":[{\"name\":\"LCP\",\"value\":1,\"rating\":\"good\",\"route\":\"/\",\"navigationType\":\"navigate\",\"url\":\"/x\"}]}",
            "{\"device\":\"mobile\",\"samples\":[{\"name\":\"LCP\",\"value\":1,\"rating\":\"great\",\"route\":\"/\",\"navigationType\":\"navigate\"}]}",
            "{\"device\":\"mobile\",\"samples\":[{\"name\":\"LCP\",\"value\":1,\"rating\":\"good\",\"route\":\"/\",\"navigationType\":\"teleport\"}]}",
            "{\"device\":\"mobile\",\"samples\":[{\"name\":\"LCP\",\"value\":1,\"rating\":\"good\",\"route\":\"/\"}]}",
        };
        for (String payload : invalid) {
            assertThatThrownBy(() -> service.parse(json.readTree(payload)))
                .as(payload).isInstanceOf(WebVitalsService.InvalidPayloadException.class);
        }
        String[] tooMany = new String[9];
        java.util.Arrays.fill(tooMany, sample("LCP", "1000", "/"));
        assertThatThrownBy(() -> service.parse(json.readTree(body("mobile", tooMany))))
            .isInstanceOf(WebVitalsService.InvalidPayloadException.class);
    }

    @Test
    void errorMessagesNeverEchoRequestValues() throws Exception {
        assertThatThrownBy(() -> service.parse(json.readTree(body("mobile", sample("LCP", "1000", "/secret-token-123")))))
            .hasMessageNotContaining("secret-token-123");
    }

    @Test
    void everyAllowedRouteIsATemplateWithoutQueryOrHost() {
        for (String route : WebVitalsRules.ROUTES) {
            assertThat(route).startsWith("/").doesNotContain("?", "#", "://", " ").hasSizeLessThanOrEqualTo(64);
        }
    }

    // ---- rate limiter ----------------------------------------------------

    private static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-15T10:00:10Z");

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void limiterCapsPerClientPerMinuteAndSeparatesClients() {
        WebVitalsProperties properties = new WebVitalsProperties();
        properties.setMaxRequestsPerMinutePerClient(3);
        MutableClock clock = new MutableClock();
        WebVitalsRateLimiter limiter = new WebVitalsRateLimiter(properties, clock);

        for (int i = 0; i < 3; i++) assertThat(limiter.tryAcquire("203.0.113.5")).isZero();
        long retryAfter = limiter.tryAcquire("203.0.113.5");
        assertThat(retryAfter).isBetween(1L, 60L).isEqualTo(50L); // 10 s into the window
        assertThat(limiter.tryAcquire("203.0.113.6")).isZero();

        clock.now = Instant.parse("2026-10-15T10:01:00Z");
        assertThat(limiter.tryAcquire("203.0.113.5")).isZero();
    }

    @Test
    void limiterAppliesAGlobalCapAcrossClients() {
        WebVitalsProperties properties = new WebVitalsProperties();
        properties.setMaxRequestsPerMinuteGlobal(4);
        WebVitalsRateLimiter limiter = new WebVitalsRateLimiter(properties, new MutableClock());
        for (int i = 0; i < 4; i++) assertThat(limiter.tryAcquire("198.51.100." + i)).isZero();
        assertThat(limiter.tryAcquire("198.51.100.99")).isPositive();
    }
}
