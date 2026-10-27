package com.harf29.commerce.checkout;

import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.checkout.CheckoutService.CheckoutView;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/checkout")
public class CheckoutController {
    private final CheckoutService checkout;
    private final com.harf29.commerce.pricing.CouponAttemptGuard couponGuard;

    public CheckoutController(
        CheckoutService checkout,
        com.harf29.commerce.pricing.CouponAttemptGuard couponGuard
    ) {
        this.checkout = checkout;
        this.couponGuard = couponGuard;
    }

    @GetMapping
    public CheckoutView get(@AuthenticationPrincipal CustomerPrincipal principal) {
        return checkout.get(requireAccount(principal));
    }

    @PutMapping("/addresses")
    public CheckoutView addresses(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody AddressSelectionRequest request
    ) {
        if (request.shippingAddressId() == null || request.billingAddressId() == null) {
            throw new CheckoutException(
                org.springframework.http.HttpStatus.BAD_REQUEST,
                "Teslimat ve fatura adresi zorunludur."
            );
        }
        return checkout.saveAddresses(
            requireAccount(principal),
            request.shippingAddressId(),
            request.billingAddressId(),
            request.billingProfile()
        );
    }

    @PutMapping("/delivery")
    public CheckoutView delivery(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody DeliverySelectionRequest request,
        jakarta.servlet.http.HttpServletRequest http
    ) {
        long accountId = requireAccount(principal);
        return couponGuard.guard(request.couponCode(), accountId, http, () -> checkout.saveDelivery(
            accountId,
            request.shippingMethod(),
            request.couponCode()
        ));
    }

    @PostMapping("/terms")
    public CheckoutView terms(
        @AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody TermsAcceptanceRequest request
    ) {
        return checkout.acceptTerms(
            requireAccount(principal),
            request.termsVersion(),
            Boolean.TRUE.equals(request.accepted())
        );
    }

    @ExceptionHandler(com.harf29.commerce.account.AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(com.harf29.commerce.account.AccountRateLimitException exception) {
        return com.harf29.commerce.account.AccountRateLimitResponses.tooManyRequests(exception);
    }

    @ExceptionHandler(CheckoutException.class)
    ResponseEntity<Map<String, String>> checkoutError(CheckoutException exception) {
        return ResponseEntity.status(exception.status())
            .body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(com.harf29.commerce.pricing.PricingException.class)
    ResponseEntity<Map<String, String>> pricingError(
        com.harf29.commerce.pricing.PricingException exception
    ) {
        return ResponseEntity.status(409)
            .body(Map.of("error", exception.getMessage()));
    }

    private long requireAccount(CustomerPrincipal principal) {
        if (principal == null) {
            throw new CheckoutException(
                org.springframework.http.HttpStatus.UNAUTHORIZED,
                "Checkout için giriş yapmalısın."
            );
        }
        return principal.accountId();
    }

    public record AddressSelectionRequest(
        Long shippingAddressId,
        Long billingAddressId,
        com.harf29.commerce.invoicing.BillingProfile billingProfile
    ) {}

    public record DeliverySelectionRequest(
        String shippingMethod,
        String couponCode
    ) {}

    public record TermsAcceptanceRequest(
        String termsVersion,
        Boolean accepted
    ) {}
}
