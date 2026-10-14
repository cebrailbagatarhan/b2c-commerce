package com.harf29.commerce.mail;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;

/** Exception-shape cases that are awkward to provoke with a real server. */
class MailFailureClassifierTests {
    @Test
    void springAuthenticationExceptionIsPermanent() {
        var result = MailFailureClassifier.classify(new MailAuthenticationException("535 bad credentials"));
        assertThat(result.outcome()).isEqualTo(MailOutcome.PERMANENT_FAILURE);
    }

    @Test
    void temporaryAuthenticationReplyIsTransient() {
        var cause = new AuthenticationFailedException("454 4.7.0 Temporary authentication failure");
        var result = MailFailureClassifier.classify(new MailSendException("failed", cause));
        assertThat(result.outcome()).isEqualTo(MailOutcome.TRANSIENT_FAILURE);
    }

    @Test
    void unbuildableMessageIsPermanent() {
        var result = MailFailureClassifier.classify(new MailParseException("bad address"));
        assertThat(result.outcome()).isEqualTo(MailOutcome.PERMANENT_FAILURE);
    }

    @Test
    void tlsNegotiationFailureBeforeDataIsTransient() {
        var cause = new MessagingException("Could not convert socket to TLS", new IOException("handshake"));
        var result = MailFailureClassifier.classify(new MailSendException("failed", cause));
        assertThat(result.outcome()).isEqualTo(MailOutcome.TRANSIENT_FAILURE);
    }

    @Test
    void unknownRuntimeErrorIsAmbiguous() {
        assertThat(MailFailureClassifier.classify(new IllegalStateException("boom")).outcome())
            .isEqualTo(MailOutcome.AMBIGUOUS);
    }

    @Test
    void ioErrorWhileSendingIsAmbiguous() {
        var cause = new MessagingException("IOException while sending message", new SocketTimeoutException("Read timed out"));
        assertThat(MailFailureClassifier.classify(new MailSendException("failed", cause)).outcome())
            .isEqualTo(MailOutcome.AMBIGUOUS);
    }

    @Test
    void detailNeverContainsRecipientAddresses() {
        var cause = new MessagingException("550 5.1.1 <victim@example.test> user unknown");
        var result = MailFailureClassifier.classify(new MailSendException("failed", cause));
        assertThat(String.valueOf(result.detail())).doesNotContain("victim@example.test");
    }
}
