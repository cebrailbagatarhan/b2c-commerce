package com.harf29.commerce.mail;

/**
 * Port to whatever actually transports e-mail (SMTP, a dev mailbox, an HTTP API provider).
 * Implementations must not throw for delivery problems: they classify the outcome. A thrown
 * exception from {@link #send} is treated by callers as {@link MailOutcome#AMBIGUOUS}.
 */
public interface MailSender {
    /** Short provider id for diagnostics (never a credential). */
    String id();

    /** False when the provider is not configured; {@link #send} then fails as a transient failure. */
    boolean ready();

    MailSendResult send(String recipient, String subject, String text);
}
