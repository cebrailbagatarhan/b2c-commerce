package com.harf29.commerce.observability;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ObservabilityFiltersTests {
    @Test
    void metricsEndpointIsAbsentWhenNoTokenIsConfigured() throws Exception {
        for (String token : new String[] {"", "   ", "too-short"}) {
            MockHttpServletResponse response = new MockHttpServletResponse();
            boolean[] reached = {false};
            new MetricsAccessFilter(token).doFilter(new MockHttpServletRequest("GET", "/actuator/prometheus"), response,
                (FilterChain) (req, res) -> reached[0] = true);
            assertThat(response.getStatus()).isEqualTo(404);
            assertThat(reached[0]).isFalse();
        }
    }

    @Test
    void metricsFilterIgnoresOtherPathsAndChecksTheBearerToken() throws Exception {
        MetricsAccessFilter filter = new MetricsAccessFilter("a-sufficiently-long-token");
        boolean[] reached = {false};
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/health"), new MockHttpServletResponse(),
            (FilterChain) (req, res) -> reached[0] = true);
        assertThat(reached[0]).isTrue();

        MockHttpServletRequest ok = new MockHttpServletRequest("GET", "/actuator/prometheus");
        ok.addHeader("Authorization", "Bearer a-sufficiently-long-token");
        reached[0] = false;
        filter.doFilter(ok, new MockHttpServletResponse(), (FilterChain) (req, res) -> reached[0] = true);
        assertThat(reached[0]).isTrue();

        MockHttpServletResponse denied = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/actuator/prometheus"), denied, (FilterChain) (req, res) -> {});
        assertThat(denied.getStatus()).isEqualTo(401);
    }

    @Test
    void requestIdIsInMdcDuringTheRequestAndClearedAfterwards() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/system/info");
        request.addHeader("X-Request-Id", "abcdefgh-1234");
        MockHttpServletResponse response = new MockHttpServletResponse();
        String[] seen = new String[1];
        new RequestIdFilter().doFilter(request, response, (FilterChain) (req, res) -> seen[0] = MDC.get(RequestIdFilter.MDC_KEY));
        assertThat(seen[0]).isEqualTo("abcdefgh-1234");
        assertThat(response.getHeader("X-Request-Id")).isEqualTo("abcdefgh-1234");
        assertThat(MDC.get(RequestIdFilter.MDC_KEY)).isNull();
        assertThat(RequestIdFilter.resolve("bad id")).isNotEqualTo("bad id");
        assertThat(RequestIdFilter.resolve(null)).hasSize(36);
    }
}
