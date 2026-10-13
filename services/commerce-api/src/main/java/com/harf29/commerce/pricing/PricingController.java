package com.harf29.commerce.pricing;

import com.harf29.commerce.account.AccountProperties;
import com.harf29.commerce.account.AccountRateLimitException;
import com.harf29.commerce.account.AccountRateLimitResponses;
import com.harf29.commerce.account.AccountRateLimitService;
import com.harf29.commerce.account.CustomerPrincipal;
import com.harf29.commerce.pricing.PricingService.Quote;
import com.harf29.commerce.pricing.PricingService.QuoteLineInput;
import com.harf29.commerce.security.ClientAddressResolver;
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
    private static final String COUPON_SCOPE = "coupon-fail";

    private final PricingService pricing;
    private final AccountRateLimitService rateLimits;
    private final AccountProperties properties;
    private final ClientAddressResolver clientAddresses;

    public PricingController(
        PricingService pricing,
        AccountRateLimitService rateLimits,
        AccountProperties properties,
        ClientAddressResolver clientAddresses
    ) {
        this.pricing = pricing;
        this.rateLimits = rateLimits;
        this.properties = properties;
        this.clientAddresses = clientAddresses;
    }

    /**
     * Only invalid coupon attempts count toward the limit (by trusted client address and, when
     * logged in, by account), so ordinary quotes and valid coupons are never throttled.
     */
    @PostMapping("/quote")
    public Quote quote(
        @RequestBody QuoteRequest request,
        @AuthenticationPrincipal Object principal,
        HttpServletRequest http
    ) {
        boolean hasCoupon = request.couponCode() != null && !request.couponCode().isBlank();
        if (!hasCoupon) return pricing.quote(request.lines(), null);

        String client = "ip:" + clientAddresses.resolve(http);
        String account = principal instanceof CustomerPrincipal customer ? "acct:" + customer.accountId() : null;
        rateLimits.assertNotBlocked(COUPON_SCOPE, client);
        if (account != null) rateLimits.assertNotBlocked(COUPON_SCOPE, account);
        try {
            return pricing.quote(request.lines(), request.couponCode());
        } catch (InvalidCouponException exception) {
            rateLimits.consume(COUPON_SCOPE, client, properties.getCouponFailureMaxAttempts());
            if (account != null) {
                rateLimits.consume(COUPON_SCOPE, account, properties.getCouponFailureAccountMaxAttempts());
            }
            throw exception;
        }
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
