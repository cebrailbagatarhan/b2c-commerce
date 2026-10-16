package com.harf29.commerce.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Guards {@code /actuator/prometheus}. The endpoint shares the public API port (hosting platforms
 * typically health-check and route only that port), so it is closed unless {@code METRICS_TOKEN} is set
 * and the scraper presents it as {@code Authorization: Bearer <token>}.
 *
 * <ul>
 *   <li>no token configured: 404 (endpoint effectively absent)</li>
 *   <li>missing/wrong token: 401</li>
 * </ul>
 * Browser traffic cannot reach it because the Next.js BFFs only proxy {@code /api/**}.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class MetricsAccessFilter extends OncePerRequestFilter {
    static final String PATH = "/actuator/prometheus";
    private final byte[] token;

    public MetricsAccessFilter(@Value("${commerce.metrics.token:}") String token) {
        this.token = token == null ? new byte[0] : token.trim().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().equals(PATH) && !request.getRequestURI().startsWith(PATH + "/");
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request, HttpServletResponse response, FilterChain chain
    ) throws ServletException, IOException {
        if (token.length < 16) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        String header = request.getHeader("Authorization");
        byte[] presented = header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)
            ? header.substring(7).trim().getBytes(StandardCharsets.UTF_8)
            : new byte[0];
        if (!MessageDigest.isEqual(token, presented)) {
            response.setHeader("WWW-Authenticate", "Bearer");
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(request, response);
    }
}
