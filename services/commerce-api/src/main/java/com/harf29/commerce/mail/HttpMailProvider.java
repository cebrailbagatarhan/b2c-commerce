package com.harf29.commerce.mail;

/**
 * Extension point for an HTTP API mail provider. No provider ships with the repository: a real
 * adapter is a Spring bean implementing this interface whose {@link #id()} equals
 * {@code MAIL_PROVIDER}. It must classify its own responses with {@link MailOutcome}:
 * <ul>
 *   <li>2xx accepted: DELIVERED_TO_PROVIDER</li>
 *   <li>4xx invalid recipient / rejected credentials / validation: PERMANENT_FAILURE</li>
 *   <li>429, 5xx and connection refused before the request was written: TRANSIENT_FAILURE</li>
 *   <li>timeout or connection loss after the request body was sent: AMBIGUOUS, unless the provider
 *       supports an idempotency key that makes a resend safe</li>
 * </ul>
 * The adapter never logs recipient addresses, bodies or credentials.
 */
public interface HttpMailProvider {
    String id();

    boolean ready();

    MailSendResult send(OutgoingMail mail);

    record OutgoingMail(String from, String recipient, String subject, String text) {}
}
