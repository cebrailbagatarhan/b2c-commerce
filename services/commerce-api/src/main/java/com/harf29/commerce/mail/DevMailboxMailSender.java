package com.harf29.commerce.mail;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;

/** Records messages in the {@link DevMailbox} instead of sending them. Local/preview only. */
public class DevMailboxMailSender implements MailSender {
    public static final String ID = "dev-mailbox";
    private static final Set<String> PRODUCTION_PROFILES = Set.of("prod", "production", "live");

    private final DevMailbox mailbox;

    public DevMailboxMailSender(DevMailbox mailbox) {
        this.mailbox = mailbox;
    }

    /** Same guard idea as the fake payment/ERP gateways: never in production. */
    public static void assertSafeToRun(boolean previewMode, Collection<String> activeProfiles) {
        if (!previewMode) {
            throw new IllegalStateException(
                "mail.provider=dev-mailbox yalnız yerel/önizleme modunda (account.preview-mode=true) çalışır; "
                    + "üretimde MAIL_PROVIDER=smtp (veya bir HTTP sağlayıcı) kalmalıdır."
            );
        }
        for (String profile : activeProfiles) {
            if (profile != null && PRODUCTION_PROFILES.contains(profile.trim().toLowerCase(Locale.ROOT))) {
                throw new IllegalStateException(
                    "mail.provider=dev-mailbox üretim benzeri profil (" + profile + ") ile çalıştırılamaz."
                );
            }
        }
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean ready() {
        return true;
    }

    @Override
    public MailSendResult send(String recipient, String subject, String text) {
        mailbox.record(recipient, subject, text);
        return MailSendResult.delivered();
    }
}
