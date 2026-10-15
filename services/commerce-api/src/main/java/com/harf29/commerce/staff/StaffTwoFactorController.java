package com.harf29.commerce.staff;

import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.SessionAuthenticationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Self-service two-factor management of the signed-in staff member. Secrets never go into URLs or logs. */
@RestController
@RequestMapping("/api/v1/admin/auth/2fa")
public class StaffTwoFactorController {
    private final StaffTwoFactorService service;
    private final StaffProperties properties;

    public StaffTwoFactorController(StaffTwoFactorService service, StaffProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @GetMapping
    public StaffTwoFactorService.Status status(@AuthenticationPrincipal StaffPrincipal principal,
                                               HttpServletResponse response) {
        noStore(response);
        return service.status(principal);
    }

    @PostMapping("/enroll/start")
    public StaffTwoFactorService.Enrolment start(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody PasswordRequest request,
        HttpServletResponse response
    ) {
        noStore(response);
        return service.startEnrolment(principal, request.password());
    }

    @PostMapping("/enroll/confirm")
    public Map<String, List<String>> confirm(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody CodeRequest request,
        HttpServletRequest http,
        HttpServletResponse response
    ) {
        noStore(response);
        return Map.of("recoveryCodes", service.confirmEnrolment(principal, token(http), request.code()));
    }

    @PostMapping("/recovery-codes")
    public Map<String, List<String>> regenerate(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody PasswordCodeRequest request,
        HttpServletResponse response
    ) {
        noStore(response);
        return Map.of("recoveryCodes", service.regenerateRecoveryCodes(principal, request.password(), request.code()));
    }

    @PostMapping("/disable")
    public ResponseEntity<Void> disable(
        @AuthenticationPrincipal StaffPrincipal principal,
        @RequestBody PasswordCodeRequest request,
        HttpServletRequest http
    ) {
        service.disable(principal, token(http), request.password(), request.code());
        return ResponseEntity.noContent().build();
    }

    private String token(HttpServletRequest http) {
        return SessionAuthenticationFilter.cookie(http, properties.getSessionCookieName());
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
            .header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, exception.retryAfterSeconds())))
            .body(Map.of("error", "Çok fazla deneme. Daha sonra tekrar deneyin."));
    }

    @ExceptionHandler(StaffAuthenticationException.class)
    ResponseEntity<Map<String, String>> unauthorized(StaffAuthenticationException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(StaffTotpCipher.TwoFactorUnavailableException.class)
    ResponseEntity<Map<String, String>> unavailable(StaffTotpCipher.TwoFactorUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", exception.getMessage()));
    }

    public record PasswordRequest(String password) {}
    public record CodeRequest(String code) {}
    public record PasswordCodeRequest(String password, String code) {}
}
