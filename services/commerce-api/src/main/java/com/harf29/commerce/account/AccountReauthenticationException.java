package com.harf29.commerce.account;

/** The caller supplied a wrong password for a sensitive action (maps to 403, not a session failure). */
public class AccountReauthenticationException extends RuntimeException {
    public AccountReauthenticationException(String message) {
        super(message);
    }
}
