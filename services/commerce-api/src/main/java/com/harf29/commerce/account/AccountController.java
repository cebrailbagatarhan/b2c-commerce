package com.harf29.commerce.account;

import com.harf29.commerce.security.ClientAddressResolver;
import com.harf29.commerce.account.AccountService.LoginResult;
import com.harf29.commerce.account.AccountService.PasswordResetRequestResult;
import com.harf29.commerce.account.AccountService.PublicAccount;
import com.harf29.commerce.account.AccountService.RegistrationResult;
import com.harf29.commerce.account.AccountService.VerificationResendResult;
import com.harf29.commerce.account.CustomerAddressRepository.AddressInput;
import com.harf29.commerce.catalog.PublicCatalogProductSummary;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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

@RestController
@RequestMapping("/api/v1/account")
public class AccountController {
    private final AccountService accounts;
    private final CustomerAddressRepository addresses;
    private final CustomerFavoriteRepository favorites;
    private final TokenCodec tokens;
    private final AccountProperties properties;
    private final ClientAddressResolver clientAddresses;

    public AccountController(
        AccountService accounts,
        CustomerAddressRepository addresses,
        CustomerFavoriteRepository favorites,
        TokenCodec tokens,
        AccountProperties properties,
        ClientAddressResolver clientAddresses
    ) {
        this.accounts = accounts;
        this.addresses = addresses;
        this.favorites = favorites;
        this.tokens = tokens;
        this.properties = properties;
        this.clientAddresses = clientAddresses;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(HttpServletRequest request, HttpServletResponse response) {
        String token = SessionAuthenticationFilter.cookie(request, AccountCsrfFilter.COOKIE_NAME);
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) {
            token = tokens.randomToken();
        }
        response.addHeader(
            HttpHeaders.SET_COOKIE,
            cookie(AccountCsrfFilter.COOKIE_NAME, token, false, Duration.ofHours(8)).toString()
        );
        return Map.of("token", token);
    }

    @PostMapping("/register")
    public ResponseEntity<RegistrationResult> register(
        @RequestBody RegisterRequest request,
        HttpServletRequest http
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
            accounts.register(request.email(), request.password(), clientKey(http))
        );
    }

    @PostMapping("/verify-email")
    public PublicAccount verify(@RequestBody TokenRequest request) {
        return accounts.verifyEmail(request.token());
    }

    @PostMapping("/verification/resend")
    public VerificationResendResult resendVerification(
        @RequestBody EmailRequest request,
        HttpServletRequest http
    ) {
        return accounts.resendVerification(request.email(), clientKey(http));
    }

    @PostMapping("/login")
    public PublicAccount login(
        @RequestBody LoginRequest request,
        HttpServletRequest http,
        HttpServletResponse response
    ) {
        LoginResult login = accounts.login(
            request.email(),
            request.password(),
            clientKey(http),
            http.getHeader(HttpHeaders.USER_AGENT)
        );
        response.addHeader(
            HttpHeaders.SET_COOKIE,
            cookie(
                properties.getSessionCookieName(),
                login.sessionToken(),
                true,
                Duration.between(java.time.Instant.now(), login.expiresAt())
            ).toString()
        );
        return login.account();
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        String raw = SessionAuthenticationFilter.cookie(
            request,
            properties.getSessionCookieName()
        );
        accounts.logout(raw);
        response.addHeader(
            HttpHeaders.SET_COOKIE,
            cookie(
                properties.getSessionCookieName(),
                "",
                true,
                Duration.ZERO
            ).toString()
        );
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public PublicAccount me(@AuthenticationPrincipal CustomerPrincipal principal) {
        return accounts.me(principal.accountId());
    }

    @PostMapping("/password/reset/request")
    public PasswordResetRequestResult resetRequest(
        @RequestBody EmailRequest request,
        HttpServletRequest http
    ) {
        return accounts.requestPasswordReset(request.email(), clientKey(http));
    }

    @PostMapping("/password/reset/confirm")
    public ResponseEntity<Void> resetConfirm(@RequestBody PasswordResetConfirmRequest request) {
        accounts.confirmPasswordReset(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/addresses")
    public List<CustomerAddress> addresses(@AuthenticationPrincipal CustomerPrincipal principal) {
        return addresses.list(principal.accountId());
    }

    @GetMapping("/addresses/{id}")
    public ResponseEntity<CustomerAddress> address(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable long id
    ) {
        return addresses.find(principal.accountId(), id)
            .map(ResponseEntity::ok)
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/addresses")
    public ResponseEntity<CustomerAddress> createAddress(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody AddressInput input
    ) {
        if (addresses.list(principal.accountId()).size() >= 20) {
            return ResponseEntity.status(HttpStatus.CONFLICT).build();
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(
            addresses.create(principal.accountId(), AccountValidation.address(input))
        );
    }

    @PutMapping("/addresses/{id}")
    public ResponseEntity<CustomerAddress> updateAddress(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable long id,
        @RequestBody AddressInput input
    ) {
        return addresses.update(
            principal.accountId(),
            id,
            AccountValidation.address(input)
        ).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/addresses/{id}")
    public ResponseEntity<Void> deleteAddress(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable long id
    ) {
        return addresses.delete(principal.accountId(), id)
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }

    @GetMapping("/favorites")
    public List<PublicCatalogProductSummary> favorites(
        @AuthenticationPrincipal CustomerPrincipal principal
    ) {
        return favorites.list(principal.accountId());
    }

    @PutMapping("/favorites/{slug}")
    public ResponseEntity<Void> addFavorite(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String slug
    ) {
        return favorites.add(principal.accountId(), slug)
            ? ResponseEntity.noContent().build()
            : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/favorites/{slug}")
    public ResponseEntity<Void> removeFavorite(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String slug
    ) {
        favorites.remove(principal.accountId(), slug);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountAuthenticationException.class)
    ResponseEntity<Map<String, String>> unauthorized(AccountAuthenticationException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
            .body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountDeliveryException.class)
    ResponseEntity<Map<String, String>> deliveryUnavailable(AccountDeliveryException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return AccountRateLimitResponses.tooManyRequests(exception);
    }


    private ResponseCookie cookie(
        String name,
        String value,
        boolean httpOnly,
        Duration maxAge
    ) {
        return ResponseCookie.from(name, value)
            .httpOnly(httpOnly)
            .secure(properties.isCookieSecure())
            .sameSite("Lax")
            .path("/")
            .maxAge(maxAge.isNegative() ? Duration.ZERO : maxAge)
            .build();
    }

    private String clientKey(HttpServletRequest request) {
        return clientAddresses.resolve(request);
    }

    public record RegisterRequest(String email, String password) {}
    public record LoginRequest(String email, String password) {}
    public record TokenRequest(String token) {}
    public record EmailRequest(String email) {}
    public record PasswordResetConfirmRequest(String token, String newPassword) {}
}
