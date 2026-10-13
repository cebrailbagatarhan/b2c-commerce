package com.harf29.commerce.pricing;

/** The supplied coupon code is unknown, expired, exhausted or not applicable to the basket. */
public class InvalidCouponException extends PricingException {
    public InvalidCouponException(String message) {
        super(message);
    }
}
