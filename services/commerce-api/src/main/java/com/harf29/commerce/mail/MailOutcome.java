package com.harf29.commerce.mail;

/** What a mail provider call told us. Drives retry, dead-letter or manual-decision handling. */
public enum MailOutcome {
    /** The provider accepted the message (SMTP: final reply to DATA was 2xx). Not proof of inbox delivery. */
    DELIVERED_TO_PROVIDER,
    /** Definitively rejected and will never succeed as-is (invalid recipient, auth rejected). No retries. */
    PERMANENT_FAILURE,
    /** Definitively not accepted, a later attempt may work (connection refused, 4xx). Normal retry. */
    TRANSIENT_FAILURE,
    /** The message may or may not have been handed over (timeout/IO error after DATA, unknown error). Never resent automatically. */
    AMBIGUOUS
}
