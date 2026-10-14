package com.harf29.commerce.account;

import com.harf29.commerce.mail.MailOutcome;

public class AccountDeliveryException extends RuntimeException {
    private final MailOutcome outcome;

    public AccountDeliveryException(String message) {
        this(message, MailOutcome.TRANSIENT_FAILURE);
    }

    public AccountDeliveryException(String message, MailOutcome outcome) {
        super(message);
        this.outcome = outcome;
    }

    public MailOutcome outcome() {
        return outcome;
    }
}
