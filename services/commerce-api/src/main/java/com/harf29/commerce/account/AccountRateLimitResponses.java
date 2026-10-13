package com.harf29.commerce.account;

import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Shared 429 body/headers so every rate-limited customer endpoint answers the same way. */
public final class AccountRateLimitResponses {
    private AccountRateLimitResponses() {}

    public static ResponseEntity<Map<String, String>> tooManyRequests(AccountRateLimitException exception) {
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS);
        if (exception.retryAfterSeconds() > 0) {
            response.header(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()));
        }
        return response.body(Map.of("error", "Too many attempts. Try again later."));
    }
}
