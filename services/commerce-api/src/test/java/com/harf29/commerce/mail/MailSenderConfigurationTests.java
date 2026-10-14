package com.harf29.commerce.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.account.AccountMailProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The dev mailbox must be impossible to enable outside preview mode and in production profiles. */
class MailSenderConfigurationTests {
    @Configuration
    @EnableConfigurationProperties
    static class Support {
        @Bean
        AccountMailProperties accountMailProperties() {
            return new AccountMailProperties();
        }
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner().withUserConfiguration(Support.class, MailSenderConfiguration.class);
    }

    @Test
    void defaultIsSmtpAndHasNoDevMailbox() {
        runner().run(context -> {
            assertThat(context.getBean(MailSender.class)).isInstanceOf(SmtpMailSender.class);
            assertThat(context).doesNotHaveBean(DevMailbox.class);
        });
    }

    @Test
    void devMailboxRefusesToStartWithoutPreviewMode() {
        runner().withPropertyValues("mail.provider=dev-mailbox")
            .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void devMailboxRefusesToStartWithProductionProfile() {
        for (String profile : new String[] {"prod", "production", "live"}) {
            runner().withPropertyValues("mail.provider=dev-mailbox", "account.preview-mode=true", "spring.profiles.active=" + profile)
                .run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void devMailboxWorksInPreviewModeAndRecordsMaskedRecipients() {
        runner().withPropertyValues("mail.provider=dev-mailbox", "account.preview-mode=true", "mail.dev-mailbox-size=2")
            .run(context -> {
                MailSender sender = context.getBean(MailSender.class);
                assertThat(sender).isInstanceOf(DevMailboxMailSender.class);
                assertThat(sender.send("alice@example.test", "Konu 1", "Gövde 1").outcome())
                    .isEqualTo(MailOutcome.DELIVERED_TO_PROVIDER);
                sender.send("bob@example.test", "Konu 2", "Gövde 2");
                sender.send("carol@example.test", "Konu 3", "Gövde 3");

                var messages = context.getBean(DevMailbox.class).recent(10);
                assertThat(messages).hasSize(2); // bounded
                assertThat(messages.getFirst().subject()).isEqualTo("Konu 3");
                assertThat(messages.getFirst().recipientMasked()).isEqualTo("c***@example.test");
                assertThat(messages.getFirst().body()).isEqualTo("Gövde 3");
            });
    }

    @Test
    void unknownProviderFailsStartup() {
        runner().withPropertyValues("mail.provider=nope").run(context -> assertThat(context).hasFailed());
    }

    @Test
    void registeredHttpProviderIsUsedAndStaysBehindTheClassificationContract() {
        runner()
            .withBean(HttpMailProvider.class, () -> new HttpMailProvider() {
                @Override public String id() { return "example-http"; }
                @Override public boolean ready() { return true; }
                @Override public MailSendResult send(OutgoingMail mail) { return MailSendResult.permanent("HTTP 422 invalid recipient"); }
            })
            .withPropertyValues("mail.provider=example-http", "account.mail.enabled=true", "account.mail.from=a@example.test",
                "account.mail.storefront-base-url=https://shop.example.test")
            .run(context -> {
                MailSender sender = context.getBean(MailSender.class);
                assertThat(sender.id()).isEqualTo("example-http");
                assertThat(sender.send("x@example.test", "k", "g").outcome()).isEqualTo(MailOutcome.PERMANENT_FAILURE);
            });
    }
}
