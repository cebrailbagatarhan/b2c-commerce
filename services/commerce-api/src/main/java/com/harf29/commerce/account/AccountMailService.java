package com.harf29.commerce.account;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class AccountMailService {
    private final ObjectProvider<JavaMailSender> mailSenders;
    private final AccountMailProperties properties;
    private final org.springframework.core.env.Environment environment;

    public AccountMailService(
        ObjectProvider<JavaMailSender> mailSenders,
        AccountMailProperties properties,
        org.springframework.core.env.Environment environment
    ) {
        this.mailSenders = mailSenders;
        this.properties = properties;
        this.environment = environment;
    }

    public void requireReady() {
        String smtpHost = environment.getProperty("spring.mail.host", "");
        if (!properties.configured()
            || smtpHost == null
            || smtpHost.isBlank()
            || mailSenders.getIfAvailable() == null) {
            throw new AccountDeliveryException(
                "E-posta gönderimi henüz yapılandırılmadı. Lütfen daha sonra tekrar dene."
            );
        }
    }

    public void sendVerification(String recipient, String token) {
        sendRaw(
            recipient,
            "29 Harf AVM e-posta doğrulama",
            "29 Harf AVM hesabını doğrulamak için bağlantıyı aç:\n\n"
                + link("/hesap/dogrula", token)
                + "\n\nBu bağlantı süreli ve tek kullanımlıktır."
        );
    }

    public void sendPasswordReset(String recipient, String token) {
        sendRaw(
            recipient,
            "29 Harf AVM parola yenileme",
            "Parolanı yenilemek için bağlantıyı aç:\n\n"
                + link("/hesap/parola-yenile", token)
                + "\n\nBu isteği sen yapmadıysan e-postayı yok sayabilirsin."
        );
    }

    public void sendRaw(String recipient, String subject, String text) {
        requireReady();
        JavaMailSender sender = mailSenders.getIfAvailable();
        if (sender == null) {
            throw new AccountDeliveryException("E-posta servisi kullanılamıyor.");
        }

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.getFrom());
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(text);

        try {
            sender.send(message);
        } catch (RuntimeException exception) {
            throw new AccountDeliveryException(
                "E-posta gönderilemedi. Lütfen birkaç dakika sonra tekrar dene."
            );
        }
    }

    private String link(String path, String token) {
        String base = properties.getStorefrontBaseUrl().replaceAll("/+$", "");
        return base + path + "?token="
            + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }
}
