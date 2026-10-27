package com.harf29.commerce.pricing;

import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.AccountRateLimitResponses;
import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLineInput;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/pricing")
public class PricingController {
    private final PricingService pricing;
    private final CouponAttemptGuard couponGuard;

    public PricingController(PricingService pricing, CouponAttemptGuard couponGuard) {
        this.pricing = pricing;
        this.couponGuard = couponGuard;
    }

    /** Invalid coupon attempts are throttled by {@link CouponAttemptGuard}; couponless quotes never are. */
    @PostMapping("/quote")
    public Quote quote(
        @RequestBody QuoteRequest request,
        @AuthenticationPrincipal Object principal,
        HttpServletRequest http
    ) {
        Long accountId = principal instanceof CustomerPrincipal customer ? customer.accountId() : null;
        return couponGuard.guard(request.couponCode(), accountId, http,
            () -> pricing.quote(request.lines(), request.couponCode()));
    }

    @ExceptionHandler(PricingException.class)
    ResponseEntity<Map<String, String>> pricingError(PricingException exception) {
        return ResponseEntity.badRequest().body(Map.of("error", exception.getMessage()));
    }

    @ExceptionHandler(AccountRateLimitException.class)
    ResponseEntity<Map<String, String>> rateLimited(AccountRateLimitException exception) {
        return AccountRateLimitResponses.tooManyRequests(exception);
    }

    public record QuoteRequest(List<QuoteLineInput> lines, String couponCode) {}
}
