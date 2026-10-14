package com.harf29.commerce.mail;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException;
import org.eclipse.angus.mail.util.MailConnectException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;

/**
 * Maps what Spring's JavaMailSender / Jakarta Mail throw to a {@link MailOutcome}.
 *
 * <ol>
 *   <li>An explicit SMTP reply code wins: 5xx is a permanent rejection, 4xx a transient one. The
 *       server answered, so the message was not accepted.</li>
 *   <li>Authentication failures are permanent unless the reply text carries a 4xx code.</li>
 *   <li>Failures to connect (refused, unreachable, DNS, connect timeout, TLS negotiation) happen
 *       before any message data was written: transient.</li>
 *   <li>Messages that cannot even be built or addressed are permanent.</li>
 *   <li>Everything else (read timeout, connection reset, EOF, unknown) may have happened after the
 *       message data was handed to the server: ambiguous, never resent automatically.</li>
 * </ol>
 * The detail never contains recipient addresses or message content.
 */
public final class MailFailureClassifier {
    private static final Pattern LEADING_CODE = Pattern.compile("^\\s*([245]\\d\\d)[ -]");

    private MailFailureClassifier() {}

    public static MailSendResult classify(Throwable failure) {
        List<Throwable> chain = flatten(failure);

        for (Throwable t : chain) {
            Integer code = smtpReturnCode(t);
            if (code != null) return fromCode(code);
        }
        for (Throwable t : chain) {
            if (t instanceof MailAuthenticationException || t instanceof AuthenticationFailedException) {
                Integer code = leadingCode(t.getMessage());
                if (code != null && code >= 400 && code < 500) return MailSendResult.transientFailure("SMTP auth temporary " + code);
                return MailSendResult.permanent("SMTP authentication rejected");
            }
        }
        for (Throwable t : chain) {
            if (t instanceof MailConnectException
                || t instanceof ConnectException
                || t instanceof UnknownHostException
                || t instanceof NoRouteToHostException) {
                return MailSendResult.transientFailure("could not connect to mail server (" + t.getClass().getSimpleName() + ")");
            }
            if (t instanceof MessagingException m && tlsNegotiationFailed(m.getMessage())) {
                return MailSendResult.transientFailure("TLS negotiation with mail server failed");
            }
        }
        for (Throwable t : chain) {
            if (t instanceof MailParseException || t instanceof MailPreparationException || t instanceof AddressException) {
                return MailSendResult.permanent("message could not be built or addressed (" + t.getClass().getSimpleName() + ")");
            }
        }
        Throwable root = chain.isEmpty() ? failure : chain.getLast();
        return MailSendResult.ambiguous("delivery outcome unknown (" + (root == null ? "unknown" : root.getClass().getSimpleName()) + ")");
    }

    private static MailSendResult fromCode(int code) {
        if (code >= 500) return MailSendResult.permanent("SMTP " + code + " rejected");
        if (code >= 400) return MailSendResult.transientFailure("SMTP " + code + " temporary");
        return MailSendResult.ambiguous("unexpected SMTP code " + code);
    }

    private static Integer smtpReturnCode(Throwable t) {
        if (t instanceof SMTPAddressFailedException e) return e.getReturnCode();
        if (t instanceof SMTPSenderFailedException e) return e.getReturnCode();
        if (t instanceof SMTPSendFailedException e) return e.getReturnCode();
        return null;
    }

    private static Integer leadingCode(String message) {
        if (message == null) return null;
        Matcher matcher = LEADING_CODE.matcher(message);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private static boolean tlsNegotiationFailed(String message) {
        if (message == null) return false;
        String text = message.toLowerCase(Locale.ROOT);
        return text.contains("could not convert socket to tls") || text.contains("starttls is required");
    }

    /** The throwable, its causes, MessagingException.next chains and Spring's per-message exceptions, once each. */
    private static List<Throwable> flatten(Throwable root) {
        List<Throwable> out = new ArrayList<>();
        Set<Throwable> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        collect(root, out, seen);
        return out;
    }

    private static void collect(Throwable t, List<Throwable> out, Set<Throwable> seen) {
        if (t == null || out.size() > 64 || !seen.add(t)) return;
        out.add(t);
        if (t instanceof MailSendException m) {
            for (Exception e : m.getMessageExceptions()) collect(e, out, seen);
        }
        if (t instanceof MessagingException m) collect(m.getNextException(), out, seen);
        collect(t.getCause(), out, seen);
    }
}
