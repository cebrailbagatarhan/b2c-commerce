package com.harf29.commerce.cart;

import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.account.SessionAuthenticationFilter;
import com.harf29.commerce.account.TokenCodec;
import com.harf29.commerce.cart.CartService.CartView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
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
@RequestMapping("/api/v1/cart")
public class CartController {
    private final CartService carts;
    private final CartProperties properties;
    private final TokenCodec tokens;

    public CartController(CartService carts, CartProperties properties, TokenCodec tokens) {
        this.carts = carts;
        this.properties = properties;
        this.tokens = tokens;
    }

    @GetMapping
    public CartView get(
        @AuthenticationPrincipal CustomerPrincipal principal,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        String rawGuest = guestCookie(request);
        String guestHash = hash(rawGuest);
        CartView result = carts.get(accountId(principal), guestHash);
        clearGuestAfterLogin(principal, rawGuest, response);
        return result;
    }

    @PostMapping("/items")
    public CartView add(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody AddItemRequest body,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        String guestHash = mutationGuestHash(principal, request, response);
        CartView result = carts.add(
            accountId(principal),
            guestHash,
            body.skuCode(),
            body.quantity() == null ? 1 : body.quantity()
        );
        clearGuestAfterLogin(principal, guestCookie(request), response);
        return result;
    }

    @PutMapping("/items/{skuCode}")
    public CartView setQuantity(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String skuCode,
        @RequestBody QuantityRequest body,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        if (body.quantity() == null) throw new CartException("Adet zorunludur.");
        String guestHash = mutationGuestHash(principal, request, response);
        CartView result = carts.setQuantity(
            accountId(principal),
            guestHash,
            skuCode,
            body.quantity()
        );
        clearGuestAfterLogin(principal, guestCookie(request), response);
        return result;
    }

    @DeleteMapping("/items/{skuCode}")
    public CartView remove(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @PathVariable String skuCode,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        String rawGuest = guestCookie(request);
        CartView result = carts.remove(accountId(principal), hash(rawGuest), skuCode);
        clearGuestAfterLogin(principal, rawGuest, response);
        return result;
    }

    @DeleteMapping
    public CartView clear(
        @AuthenticationPrincipal CustomerPrincipal principal,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        String rawGuest = guestCookie(request);
        CartView result = carts.clear(accountId(principal), hash(rawGuest));
        clearGuestAfterLogin(principal, rawGuest, response);
        return result;
    }

    @PostMapping("/merge")
    public ResponseEntity<CartView> merge(
        @AuthenticationPrincipal CustomerPrincipal principal,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String rawGuest = guestCookie(request);
        CartView result = carts.get(principal.accountId(), hash(rawGuest));
        clearGuestAfterLogin(principal, rawGuest, response);
        return ResponseEntity.ok(result);
    }

    @ExceptionHandler(CartException.class)
    ResponseEntity<Map<String, String>> cartError(CartException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(Map.of("error", exception.getMessage()));
    }

    private Long accountId(CustomerPrincipal principal) {
        return principal == null ? null : principal.accountId();
    }

    private String mutationGuestHash(
        CustomerPrincipal principal,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        String raw = guestCookie(request);
        String existingHash = hash(raw);
        if (principal != null) return existingHash;
        if (existingHash != null && carts.hasOpenGuest(existingHash)) {
            return existingHash;
        }

        String token = tokens.randomToken();
        response.addHeader(HttpHeaders.SET_COOKIE, guestCookie(token, guestMaxAge()).toString());
        return tokens.sha256(token);
    }

    private String guestCookie(HttpServletRequest request) {
        return SessionAuthenticationFilter.cookie(request, properties.getCookieName());
    }

    private String hash(String raw) {
        return raw == null || raw.isBlank() ? null : tokens.sha256(raw);
    }

    private void clearGuestAfterLogin(
        CustomerPrincipal principal,
        String rawGuest,
        HttpServletResponse response
    ) {
        if (principal != null && rawGuest != null && !carts.hasOpenGuest(hash(rawGuest))) {
            clearGuestCookie(response);
        }
    }

    private void clearGuestCookie(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, guestCookie("", Duration.ZERO).toString());
    }

    private ResponseCookie guestCookie(String value, Duration maxAge) {
        return ResponseCookie.from(properties.getCookieName(), value)
            .httpOnly(true)
            .secure(properties.isCookieSecure())
            .sameSite("Lax")
            .path("/")
            .maxAge(maxAge)
            .build();
    }

    private Duration guestMaxAge() {
        return Duration.ofDays(Math.max(1, properties.getGuestTtlDays()));
    }

    public record AddItemRequest(String skuCode, Integer quantity) {}
    public record QuantityRequest(Integer quantity) {}
}
