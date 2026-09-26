package com.harf29.commerce.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class AccountCsrfFilter extends OncePerRequestFilter {
    public static final String COOKIE_NAME = "29harf_csrf";
    public static final String HEADER_NAME = "X-CSRF-Token";
    private static final Set<String> SAFE = Set.of("GET", "HEAD", "OPTIONS");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        boolean protectedApi = uri.startsWith("/api/v1/account/")
            || uri.startsWith("/api/v1/cart")
            || uri.startsWith("/api/v1/checkout")
            || uri.startsWith("/api/v1/orders")
            || uri.startsWith("/api/v1/admin");
        return !protectedApi || SAFE.contains(request.getMethod());
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String cookie = SessionAuthenticationFilter.cookie(request, COOKIE_NAME);
        String header = request.getHeader(HEADER_NAME);
        if (cookie == null || header == null || !MessageDigest.isEqual(
            cookie.getBytes(StandardCharsets.UTF_8),
            header.getBytes(StandardCharsets.UTF_8)
        )) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "CSRF token required");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
