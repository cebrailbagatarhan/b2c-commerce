package com.harf29.commerce.account;

import com.harf29.commerce.brand.BrandProperties;
import com.harf29.commerce.mail.MailSendResult;
import com.harf29.commerce.mail.MailSender;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Service;

/** Direct (non-outbox) account mails. Transport is the {@link MailSender} port. */
@Service
public class AccountMailService {
    private final MailSender sender;
    private final AccountMailProperties properties;
    private final BrandProperties brand;

    public AccountMailService(MailSender sender, AccountMailProperties properties, BrandProperties brand) {
        this.sender = sender;
        this.properties = properties;
        this.brand = brand;
    }

    public void requireReady() {
        if (!sender.ready()) {
            throw new AccountDeliveryException(
                "E-posta gönderimi henüz yapılandırılmadı. Lütfen daha sonra tekrar dene."
            );
        }
    }

    public void sendVerification(String recipient, String token) {
        sendRaw(
            recipient,
            brand.getBrandName() + " e-posta doğrulama",
            brand.getBrandName() + " hesabını doğrulamak için bağlantıyı aç:\n\n"
                + link("/hesap/dogrula", token)
                + "\n\nBu bağlantı süreli ve tek kullanımlıktır."
        );
    }

    public void sendPasswordReset(String recipient, String token) {
        sendRaw(
            recipient,
            brand.getBrandName() + " parola yenileme",
            "Parolanı yenilemek için bağlantıyı aç:\n\n"
                + link("/hesap/parola-yenile", token)
                + "\n\nBu isteği sen yapmadıysan e-postayı yok sayabilirsin."
        );
    }

    public void sendRaw(String recipient, String subject, String text) {
        requireReady();
        MailSendResult result = sender.send(recipient, subject, text);
        if (!result.isDelivered()) {
            throw new AccountDeliveryException(
                "E-posta gönderilemedi. Lütfen birkaç dakika sonra tekrar dene.",
                result.outcome()
            );
        }
    }

    private String link(String path, String token) {
        String base = properties.getStorefrontBaseUrl().replaceAll("/+$", "");
        return base + path + "?token="
            + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }
}
