package com.harf29.commerce.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestBodyLimitFilterTests {
    private static final int LIMIT = 2048;
    private final RequestBodyLimitFilter filter = new RequestBodyLimitFilter(LIMIT);

    private static MockHttpServletRequest post(String path, byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setContent(body);
        request.setContentType("application/json");
        return request;
    }

    @Test
    void declaredOversizeBodyIsRefusedWithoutInvokingTheChain() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] reached = {false};
        filter.doFilter(post("/api/v1/payments/webhooks/fake", new byte[LIMIT + 1]), response,
            (FilterChain) (req, res) -> reached[0] = true);
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(reached[0]).isFalse();
    }

    @Test
    void bodyWithinTheLimitPassesAndIsReadable() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        int[] total = {0};
        filter.doFilter(post("/api/v1/account/login", new byte[LIMIT]), response, (FilterChain) (req, res) -> {
            total[0] = req.getInputStream().readAllBytes().length;
        });
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(total[0]).isEqualTo(LIMIT);
    }

    @Test
    void undeclaredLengthIsCountedWhileReading() {
        MockHttpServletRequest chunked = new MockHttpServletRequest("POST", "/api/v1/carriers/webhooks/fake") {
            @Override
            public long getContentLengthLong() {
                return -1;
            }
        };
        chunked.setContent(new byte[LIMIT * 4]);
        chunked.setContentType("application/json");
        assertThatThrownBy(() -> filter.doFilter(chunked, new MockHttpServletResponse(),
            (FilterChain) (req, res) -> req.getInputStream().readAllBytes()))
            .isInstanceOf(IOException.class)
            .hasMessageContaining("exceeds");
    }

    @Test
    void multipartUploadsAreExempt() throws Exception {
        MockHttpServletRequest upload = post("/api/v1/admin/catalog/products/1/media", new byte[LIMIT * 10]);
        upload.setContentType("multipart/form-data; boundary=x");
        boolean[] reached = {false};
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(upload, response, (FilterChain) (req, res) -> reached[0] = true);
        assertThat(reached[0]).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }
}
