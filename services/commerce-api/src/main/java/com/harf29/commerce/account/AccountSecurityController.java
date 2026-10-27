package com.harf29.commerce.account;

import com.harf29.commerce.account.AccountService.PublicAccount;
import com.harf29.commerce.account.CustomerSessionRepository.SessionRow;
import com.harf29.commerce.security.ClientAddressResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Account security, sessions, KVKK export and erasure. All routes require a customer session. */
@RestController
@RequestMapping("/api/v1/account")
public class AccountSecurityController {
    private final AccountSecurityService security;
    private final AccountPrivacyService privacy;
    private final AccountProperties properties;
    private final ClientAddressResolver clientAddresses;

    public AccountSecurityController(
        AccountSecurityService security,
        AccountPrivacyService privacy,
        AccountProperties properties,
        ClientAddressResolver clientAddresses
    ) {
        this.security = security;
        this.privacy = privacy;
        this.properties = properties;
        this.clientAddresses = clientAddresses;
    }

    @PostMapping("/password/change")
    public ResponseEntity<Void> changePassword(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody PasswordChangeRequest request,
        HttpServletRequest http
    ) {
        security.changePassword(
            principal.accountId(),
            sessionToken(http),
            request.currentPassword(),
            request.newPassword(),
            clientAddresses.resolve(http)
        );
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/profile")
    public PublicAccount updateProfile(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody ProfileRequest request
    ) {
        return security.updateProfile(
            principal.accountId(), request.version(), request.fullName(), request.phone()
        );
    }

    @GetMapping("/sessions")
    public List<SessionRow> sessions(
        @AuthenticationPrincipal CustomerPrincipal principal,
        HttpServletRequest http
    ) {
        return security.listSessions(principal.accountId(), sessionToken(http));
    }

    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> revokeSession(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable long id,
        HttpServletRequest http,
        HttpServletResponse response
    ) {
        boolean current = security.revokeSession(principal.accountId(), sessionToken(http), id);
        if (current) clearSessionCookie(response);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/sessions/revoke-others")
    public Map<String, Integer> revokeOthers(
        @AuthenticationPrincipal CustomerPrincipal principal,
        HttpServletRequest http
    ) {
        return Map.of("revoked", security.revokeOtherSessions(principal.accountId(), sessionToken(http)));
    }

    @GetMapping("/data-export")
    public ResponseEntity<Map<String, Object>> export(
        @AuthenticationPrincipal CustomerPrincipal principal,
        HttpServletRequest http
    ) {
        Map<String, Object> body = privacy.export(principal.accountId(), clientAddresses.resolve(http));
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .header(
                HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename("29harf-verilerim.json").build().toString()
            )
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .body(body);
    }

    @PostMapping("/delete")
    public ResponseEntity<Void> delete(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody DeleteRequest request,
        HttpServletRequest http,
        HttpServletResponse response
    ) {
        privacy.delete(principal.accountId(), request.password(), clientAddresses.resolve(http));
        clearSessionCookie(response);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountAuthenticationException.class)
    ResponseEntity<Map<String, String>> unauthorized(AccountAuthenticationException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountReauthenticationException.class)
    ResponseEntity<Map<String, String>> wrongPassword(AccountReauthenticationException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountConflictException.class)
    ResponseEntity<Map<String, String>> conflict(AccountConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountNotFoundException.class)
    ResponseEntity<Void> notFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return AccountRateLimitResponses.tooManyRequests(exception);
    }

    private String sessionToken(HttpServletRequest request) {
        return SessionAuthenticationFilter.cookie(request, properties.getSessionCookieName());
    }

    private void clearSessionCookie(HttpServletResponse response) {
        response.addHeader(
            HttpHeaders.SET_COOKIE,
            ResponseCookie.from(properties.getSessionCookieName(), "")
                .httpOnly(true)
                .secure(properties.isCookieSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ZERO)
                .build()
                .toString()
        );
    }

    public record PasswordChangeRequest(String currentPassword, String newPassword) {}
    public record ProfileRequest(String fullName, String phone, Integer version) {}
    public record DeleteRequest(String password) {}
}
