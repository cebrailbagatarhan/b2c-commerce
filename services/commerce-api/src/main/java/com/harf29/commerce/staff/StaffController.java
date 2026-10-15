package com.harf29.commerce.staff;

import com.harf29.commerce.security.ClientAddressResolver;
import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.SessionAuthenticationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/auth")
public class StaffController {
    private final StaffService service;
    private final StaffProperties properties;
    private final ClientAddressResolver clientAddresses;

    public StaffController(StaffService service, StaffProperties properties,
                           ClientAddressResolver clientAddresses) {
        this.service = service;
        this.properties = properties;
        this.clientAddresses = clientAddresses;
    }

    /**
     * Step one. Returns the staff profile and sets the session cookie, or, when a second factor is
     * due, {@code {"twoFactorRequired":true,"challenge":...}} without any cookie.
     */
    @PostMapping("/login")
    public Object login(
        @RequestBody LoginRequest request,
        HttpServletRequest http,
        HttpServletResponse response
    ) {
        StaffService.LoginResult login = service.login(
            request.email(),
            request.password(),
            clientKey(http)
        );
        return respond(login, response);
    }

    /** Step two: the ticket from step one plus an authenticator or recovery code. */
    @PostMapping("/login/2fa")
    public Object loginSecondStep(
        @RequestBody TwoFactorLoginRequest request,
        HttpServletRequest http,
        HttpServletResponse response
    ) {
        return respond(service.completeTwoFactor(request.challenge(), request.code(), clientKey(http)), response);
    }

    private Object respond(StaffService.LoginResult login, HttpServletResponse response) {
        response.addHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (login.challenge() != null) {
            return Map.of("twoFactorRequired", true, "challenge", login.challenge());
        }
        Duration maxAge = Duration.between(
            OffsetDateTime.now(ZoneOffset.UTC),
            login.expiresAt()
        );
        response.addHeader(
            HttpHeaders.SET_COOKIE,
            cookie(properties.getSessionCookieName(), login.sessionToken(), maxAge).toString()
        );
        return login.staff();
    }

    @GetMapping("/me")
    public StaffService.PublicStaff me(@AuthenticationPrincipal StaffPrincipal principal) {
        return service.me(principal);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
        @AuthenticationPrincipal StaffPrincipal principal,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        String raw = SessionAuthenticationFilter.cookie(
            request,
            properties.getSessionCookieName()
        );
        service.logout(raw, principal);
        response.addHeader(
            HttpHeaders.SET_COOKIE,
            cookie(properties.getSessionCookieName(), "", Duration.ZERO).toString()
        );
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody PasswordChangeRequest request,
        HttpServletRequest http
    ) {
        String raw = SessionAuthenticationFilter.cookie(http, properties.getSessionCookieName());
        service.changePassword(principal, raw, request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
            .body(Map.of("error", "Çok fazla giriş denemesi. Daha sonra tekrar deneyin."));
    }

    @ExceptionHandler(StaffAuthenticationException.class)
    ResponseEntity<Map<String, String>> unauthorized(StaffAuthenticationException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(StaffTwoFactorService.TwoFactorChallengeException.class)
    ResponseEntity<Map<String, String>> challengeGone(StaffTwoFactorService.TwoFactorChallengeException exception) {
        return ResponseEntity.status(HttpStatus.GONE).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(StaffTotpCipher.TwoFactorUnavailableException.class)
    ResponseEntity<Map<String, String>> twoFactorUnavailable(StaffTotpCipher.TwoFactorUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", exception.getMessage()));
    }

    private String clientKey(HttpServletRequest request) {
        return clientAddresses.resolve(request);
    }

    private ResponseCookie cookie(String name, String value, Duration maxAge) {
        return ResponseCookie.from(name, value)
            .httpOnly(true)
            .secure(properties.isCookieSecure())
            .sameSite("Lax")
            .path("/")
            .maxAge(maxAge.isNegative() ? Duration.ZERO : maxAge)
            .build();
    }

    public record LoginRequest(String email, String password) {}
    public record TwoFactorLoginRequest(String challenge, String code) {}
    public record PasswordChangeRequest(String currentPassword, String newPassword) {}
}
