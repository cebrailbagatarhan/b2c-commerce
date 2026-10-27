package com.harf29.commerce.mail;

import com.harf29.commerce.account.AccountMailProperties;
import org.springframework.core.env.Environment;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** SMTP transport through Spring's JavaMailSender. Behaviour of the former AccountMailService, now classified. */
public class SmtpMailSender implements MailSender {
    public static final String ID = "smtp";

    private final org.springframework.beans.factory.ObjectProvider<JavaMailSender> mailSenders;
    private final AccountMailProperties properties;
    private final Environment environment;

    public SmtpMailSender(
        org.springframework.beans.factory.ObjectProvider<JavaMailSender> mailSenders,
        AccountMailProperties properties,
        Environment environment
    ) {
        this.mailSenders = mailSenders;
        this.properties = properties;
        this.environment = environment;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean ready() {
        String smtpHost = environment.getProperty("spring.mail.host", "");
        return properties.configured()
            && smtpHost != null
            && !smtpHost.isBlank()
            && mailSenders.getIfAvailable() != null;
    }

    @Override
    public MailSendResult send(String recipient, String subject, String text) {
        JavaMailSender sender = ready() ? mailSenders.getIfAvailable() : null;
        if (sender == null) {
            return MailSendResult.transientFailure("mail transport is not configured");
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(properties.getFrom());
            message.setTo(recipient);
            message.setSubject(subject);
            message.setText(text);
            sender.send(message);
            return MailSendResult.delivered();
        } catch (RuntimeException exception) {
            return MailFailureClassifier.classify(exception);
        }
    }
}
