package com.harf29.commerce.mail;

/**
 * Outcome of one send attempt. {@code detail} is safe to persist: a short reason without
 * recipient addresses or message content.
 */
public record MailSendResult(MailOutcome outcome, String detail) {
    public static MailSendResult delivered() {
        return new MailSendResult(MailOutcome.DELIVERED_TO_PROVIDER, null);
    }

    public static MailSendResult permanent(String detail) {
        return new MailSendResult(MailOutcome.PERMANENT_FAILURE, detail);
    }

    public static MailSendResult transientFailure(String detail) {
        return new MailSendResult(MailOutcome.TRANSIENT_FAILURE, detail);
    }

    public static MailSendResult ambiguous(String detail) {
        return new MailSendResult(MailOutcome.AMBIGUOUS, detail);
    }

    public boolean isDelivered() {
        return outcome == MailOutcome.DELIVERED_TO_PROVIDER;
    }
}
