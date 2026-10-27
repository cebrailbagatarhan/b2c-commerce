package com.harf29.commerce.staff;

import com.harf29.commerce.account.SessionAuthenticationFilter;
import com.harf29.commerce.account.TokenCodec;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class StaffAuthenticationFilter extends OncePerRequestFilter {
    private static final java.util.Set<String> MUST_CHANGE_ALLOWED = java.util.Set.of(
        "/api/v1/admin/auth/me",
        "/api/v1/admin/auth/logout",
        "/api/v1/admin/auth/password"
    );
    // A role that requires a second factor may only enrol (and read its profile / leave) until done.
    private static final java.util.Set<String> ENROLMENT_ALLOWED = java.util.Set.of(
        "/api/v1/admin/auth/me",
        "/api/v1/admin/auth/logout",
        "/api/v1/admin/auth/password",
        "/api/v1/admin/auth/2fa",
        "/api/v1/admin/auth/2fa/enroll/start",
        "/api/v1/admin/auth/2fa/enroll/confirm"
    );
    private final StaffSessionRepository sessions;
    private final StaffProperties properties;
    private final TokenCodec tokens;
    private final StaffTwoFactorService twoFactor;

    public StaffAuthenticationFilter(
        StaffSessionRepository sessions,
        StaffProperties properties,
        TokenCodec tokens,
        StaffTwoFactorService twoFactor
    ) {
        this.sessions = sessions;
        this.properties = properties;
        this.tokens = tokens;
        this.twoFactor = twoFactor;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Cookies are shared across localhost ports. A valid staff session must
        // not replace the customer principal on storefront requests.
        return !SessionAuthenticationFilter.isStaffRequest(request);
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String raw = SessionAuthenticationFilter.cookie(
                request,
                properties.getSessionCookieName()
            );
            if (raw != null && !raw.isBlank()) {
                var found = sessions.authenticate(tokens.sha256(raw));
                if (found.isPresent() && found.get().mustChangePassword()
                    && !MUST_CHANGE_ALLOWED.contains(request.getRequestURI())) {
                    // A forced password change blocks every other admin API until completed.
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(
                        "{\"error\":\"Devam etmeden önce parolanızı değiştirin.\",\"code\":\"PASSWORD_CHANGE_REQUIRED\"}");
                    return;
                }
                if (found.isPresent() && !ENROLMENT_ALLOWED.contains(request.getRequestURI())
                    && twoFactor.enrolmentRequired(found.get().staffId(), found.get().roles())) {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(
                        "{\"error\":\"Devam etmeden önce iki adımlı doğrulamayı kurun.\",\"code\":\"TWO_FACTOR_ENROLMENT_REQUIRED\"}");
                    return;
                }
                found.ifPresent(principal -> {
                    var authorities = new ArrayList<SimpleGrantedAuthority>();
                    authorities.add(new SimpleGrantedAuthority("ROLE_STAFF"));
                    principal.roles().forEach(role ->
                        authorities.add(new SimpleGrantedAuthority("ROLE_" + role))
                    );
                    var authentication = UsernamePasswordAuthenticationToken.authenticated(
                        principal,
                        null,
                        authorities
                    );
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                });
            }
        }
        filterChain.doFilter(request, response);
    }
}
