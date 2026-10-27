package com.harf29.commerce.account;

import com.harf29.commerce.account.AccountEmailChangeService.PendingView;
import com.harf29.commerce.account.AccountEmailChangeService.RequestResult;
import com.harf29.commerce.security.ClientAddressResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** E-mail change: request/status/cancel need a customer session; confirm and cancel-by-link are token based. */
@RestController
@RequestMapping("/api/v1/account/email-change")
public class AccountEmailChangeController {
    private final AccountEmailChangeService service;
    private final AccountProperties properties;
    private final ClientAddressResolver clientAddresses;

    public AccountEmailChangeController(
        AccountEmailChangeService service,
        AccountProperties properties,
        ClientAddressResolver clientAddresses
    ) {
        this.service = service;
        this.properties = properties;
        this.clientAddresses = clientAddresses;
    }

    @PostMapping
    public ResponseEntity<RequestResult> request(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody ChangeRequest request,
        HttpServletRequest http
    ) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(service.request(
            principal.accountId(), request.currentPassword(), request.newEmail(), clientAddresses.resolve(http)
        ));
    }

    @GetMapping
    public Map<String, Object> pending(@AuthenticationPrincipal CustomerPrincipal principal) {
        PendingView view = service.pending(principal.accountId()).orElse(null);
        return view == null ? Map.of("pending", false) : Map.of(
            "pending", true,
            "newEmailMasked", view.newEmailMasked(),
            "requestedAt", view.requestedAt(),
            "expiresAt", view.expiresAt()
        );
    }

    @DeleteMapping
    public ResponseEntity<Void> cancelPending(
        @AuthenticationPrincipal CustomerPrincipal principal,
        HttpServletRequest http
    ) {
        service.cancelPending(principal.accountId(), clientAddresses.resolve(http));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/confirm")
    public Map<String, Object> confirm(@RequestBody TokenRequest request, HttpServletRequest http) {
        AccountEmailChangeService.ConfirmResult result = service.confirm(
            request.token(),
            SessionAuthenticationFilter.cookie(http, properties.getSessionCookieName()),
            clientAddresses.resolve(http)
        );
        // The undo token only ever travels by mail; it is echoed solely when test tokens are exposed.
        return result.testUndoToken() == null
            ? Map.of("confirmed", true)
            : Map.of("confirmed", true, "testUndoToken", result.testUndoToken());
    }

    /** One-time undo link from the old address, valid for account.email-change-undo-hours. */
    @PostMapping("/undo")
    public Map<String, Object> undo(@RequestBody TokenRequest request, HttpServletRequest http) {
        AccountEmailChangeService.UndoResult result = service.undo(request.token(), clientAddresses.resolve(http));
        return result.testResetToken() == null
            ? Map.of("undone", true)
            : Map.of("undone", true, "testResetToken", result.testResetToken());
    }

    @PostMapping("/cancel")
    public ResponseEntity<Void> cancelByLink(@RequestBody TokenRequest request, HttpServletRequest http) {
        service.cancelByToken(request.token(), clientAddresses.resolve(http));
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

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return AccountRateLimitResponses.tooManyRequests(exception);
    }

    public record ChangeRequest(String currentPassword, String newEmail) {}
    public record TokenRequest(String token) {}
}
