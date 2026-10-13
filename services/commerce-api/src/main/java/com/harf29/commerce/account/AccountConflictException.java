package com.harf29.commerce.account;

/** State conflict: stale profile version or an account that cannot be deleted yet (maps to 409). */
public class AccountConflictException extends RuntimeException {
    public AccountConflictException(String message) {
        super(message);
    }
}
