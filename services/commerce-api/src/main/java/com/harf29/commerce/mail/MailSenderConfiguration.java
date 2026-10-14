package com.harf29.commerce.mail;

import com.harf29.commerce.account.AccountMailProperties;
import java.util.Arrays;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Chooses the mail transport from {@code MAIL_PROVIDER}: {@code smtp} (default), {@code dev-mailbox}
 * (preview only) or the id of an {@link HttpMailProvider} bean.
 */
@Configuration
public class MailSenderConfiguration {
    @Bean
    MailSender commerceMailSender(
        @Value("${mail.provider:smtp}") String configured,
        ObjectProvider<JavaMailSender> javaMailSenders,
        AccountMailProperties accountMail,
        Environment environment,
        @Value("${account.preview-mode:false}") boolean previewMode,
        ObjectProvider<DevMailbox> devMailbox,
        ObjectProvider<HttpMailProvider> httpProviders
    ) {
        String provider = configured == null ? SmtpMailSender.ID : configured.trim().toLowerCase(java.util.Locale.ROOT);
        if (provider.isEmpty() || SmtpMailSender.ID.equals(provider)) {
            return new SmtpMailSender(javaMailSenders, accountMail, environment);
        }
        if (DevMailboxMailSender.ID.equals(provider)) {
            DevMailboxMailSender.assertSafeToRun(previewMode, Arrays.asList(environment.getActiveProfiles()));
            return new DevMailboxMailSender(devMailbox.getObject());
        }
        for (HttpMailProvider http : httpProviders.orderedStream().toList()) {
            if (provider.equals(http.id())) return new HttpProviderMailSender(http, accountMail);
        }
        throw new IllegalStateException(
            "Bilinmeyen mail.provider değeri: " + provider + " (smtp|dev-mailbox veya kayıtlı bir HttpMailProvider id'si)"
        );
    }

    /** The mailbox only exists when the dev provider is selected, so production has nothing to expose. */
    @Bean
    @ConditionalOnProperty(name = "mail.provider", havingValue = DevMailboxMailSender.ID)
    DevMailbox devMailbox(@Value("${mail.dev-mailbox-size:100}") int size) {
        return new DevMailbox(size);
    }

    private static final class HttpProviderMailSender implements MailSender {
        private final HttpMailProvider delegate;
        private final AccountMailProperties properties;

        HttpProviderMailSender(HttpMailProvider delegate, AccountMailProperties properties) {
            this.delegate = delegate;
            this.properties = properties;
        }

        @Override public String id() { return delegate.id(); }
        @Override public boolean ready() { return properties.configured() && delegate.ready(); }

        @Override
        public MailSendResult send(String recipient, String subject, String text) {
            if (!ready()) return MailSendResult.transientFailure("mail transport is not configured");
            return delegate.send(new HttpMailProvider.OutgoingMail(properties.getFrom(), recipient, subject, text));
        }
    }
}
