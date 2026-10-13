package com.harf29.commerce.account;

public class AccountRateLimitException extends RuntimeException {
    private final long retryAfterSeconds;

    public AccountRateLimitException() {
        this(0);
    }

    public AccountRateLimitException(long retryAfterSeconds) {
        super(null, null, false, false);
        this.retryAfterSeconds = Math.max(0, retryAfterSeconds);
    }

    /** Seconds until the block is lifted; 0 when unknown. */
    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
