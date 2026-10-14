package com.harf29.commerce.pricing;

import com.harf29.commerce.account.AccountProperties;
import com.harf29.commerce.account.AccountRateLimitService;
import com.harf29.commerce.security.ClientAddressResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Throttles guessing of customer-entered coupon codes. Every endpoint that evaluates a coupon the
 * customer typed must run the evaluation through {@link #guard}; the buckets (trusted client address
 * and, when logged in, account) are shared across endpoints. Only invalid attempts consume budget, and
 * requests without a coupon are never limited. Call it outside any surrounding transaction so the
 * failure counter is not rolled back together with the failed request.
 */
@Component
public class CouponAttemptGuard {
    private static final String COUPON_SCOPE = "coupon-fail";

    private final AccountRateLimitService rateLimits;
    private final AccountProperties properties;
    private final ClientAddressResolver clientAddresses;

    public CouponAttemptGuard(
        AccountRateLimitService rateLimits,
        AccountProperties properties,
        ClientAddressResolver clientAddresses
    ) {
        this.rateLimits = rateLimits;
        this.properties = properties;
        this.clientAddresses = clientAddresses;
    }

    public <T> T guard(String couponCode, Long accountId, HttpServletRequest http, Supplier<T> evaluation) {
        if (couponCode == null || couponCode.isBlank()) return evaluation.get();
        String client = "ip:" + clientAddresses.resolve(http);
        String account = accountId == null ? null : "acct:" + accountId;
        rateLimits.assertNotBlocked(COUPON_SCOPE, client);
        if (account != null) rateLimits.assertNotBlocked(COUPON_SCOPE, account);
        try {
            return evaluation.get();
        } catch (InvalidCouponException exception) {
            rateLimits.consume(COUPON_SCOPE, client, properties.getCouponFailureMaxAttempts());
            if (account != null) {
                rateLimits.consume(COUPON_SCOPE, account, properties.getCouponFailureAccountMaxAttempts());
            }
            throw exception;
        }
    }
}
