package com.harf29.commerce.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.account.AccountMailProperties;
import com.harf29.commerce.mail.FakeSmtpServer.Scenario;
import java.io.IOException;
import java.net.ServerSocket;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;

/** Real JavaMailSender (Angus) against a scripted SMTP server: one test per outcome class. */
class SmtpMailSenderClassificationTests {
    private static final String RECIPIENT = "someone@example.test";

    private SmtpMailSender senderFor(int port, boolean auth) {
        JavaMailSenderImpl impl = new JavaMailSenderImpl();
        impl.setHost("127.0.0.1");
        impl.setPort(port);
        Properties props = impl.getJavaMailProperties();
        props.put("mail.smtp.connectiontimeout", "1500");
        props.put("mail.smtp.timeout", "1500");
        props.put("mail.smtp.writetimeout", "1500");
        props.put("mail.smtp.starttls.enable", "false");
        if (auth) {
            impl.setUsername("user");
            impl.setPassword("not-a-real-password");
            props.put("mail.smtp.auth", "true");
            props.put("mail.smtp.auth.mechanisms", "PLAIN");
        }
        AccountMailProperties account = new AccountMailProperties();
        account.setEnabled(true);
        account.setFrom("no-reply@example.test");
        account.setStorefrontBaseUrl("https://shop.example.test");
        MockEnvironment environment = new MockEnvironment().withProperty("spring.mail.host", "127.0.0.1");
        var provider = new StaticListableBeanFactory(Map.<String, Object>of("sender", impl))
            .getBeanProvider(JavaMailSender.class);
        return new SmtpMailSender(provider, account, environment);
    }

    private MailSendResult send(Scenario scenario, boolean auth) throws Exception {
        try (FakeSmtpServer server = new FakeSmtpServer(scenario)) {
            MailSendResult result = senderFor(server.port(), auth).send(RECIPIENT, "Konu", "Gövde");
            if (scenario == Scenario.ACCEPT) assertThat(server.receivedBodies()).hasSize(1);
            return result;
        }
    }

    @Test
    void acceptedMessageIsDeliveredToProvider() throws Exception {
        MailSendResult result = send(Scenario.ACCEPT, false);
        assertThat(result.outcome()).isEqualTo(MailOutcome.DELIVERED_TO_PROVIDER);
    }

    @Test
    void invalidRecipientIsPermanent() throws Exception {
        MailSendResult result = send(Scenario.REJECT_RCPT_550, false);
        assertThat(result.outcome()).isEqualTo(MailOutcome.PERMANENT_FAILURE);
        assertThat(result.detail()).contains("550").doesNotContain("example.test");
    }

    @Test
    void rejectedCredentialsArePermanent() throws Exception {
        MailSendResult result = send(Scenario.REJECT_AUTH_535, true);
        assertThat(result.outcome()).isEqualTo(MailOutcome.PERMANENT_FAILURE);
    }

    @Test
    void messageRejectedAfterDataWithFiveHundredIsPermanent() throws Exception {
        MailSendResult result = send(Scenario.REJECT_DATA_END_554, false);
        assertThat(result.outcome()).isEqualTo(MailOutcome.PERMANENT_FAILURE);
    }

    @Test
    void temporaryRecipientRejectionIsTransient() throws Exception {
        MailSendResult result = send(Scenario.REJECT_RCPT_450, false);
        assertThat(result.outcome()).isEqualTo(MailOutcome.TRANSIENT_FAILURE);
        assertThat(result.detail()).contains("450");
    }

    @Test
    void explicitFourHundredReplyAfterDataIsTransient() throws Exception {
        // The server answered, so the message is known not to be queued.
        MailSendResult result = send(Scenario.TEMPFAIL_DATA_END_451, false);
        assertThat(result.outcome()).isEqualTo(MailOutcome.TRANSIENT_FAILURE);
    }

    @Test
    void connectionRefusedBeforeDataIsTransient() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        MailSendResult result = senderFor(closedPort, false).send(RECIPIENT, "Konu", "Gövde");
        assertThat(result.outcome()).isEqualTo(MailOutcome.TRANSIENT_FAILURE);
    }

    @Test
    void connectionDroppedAfterDataWasSentIsAmbiguous() throws Exception {
        try (FakeSmtpServer server = new FakeSmtpServer(Scenario.DROP_AFTER_DATA)) {
            MailSendResult result = senderFor(server.port(), false).send(RECIPIENT, "Konu", "Gövde");
            assertThat(server.receivedBodies()).hasSize(1); // the body really did arrive
            assertThat(result.outcome()).isEqualTo(MailOutcome.AMBIGUOUS);
        }
    }

    @Test
    void readTimeoutAfterDataWasSentIsAmbiguous() throws Exception {
        try (FakeSmtpServer server = new FakeSmtpServer(Scenario.STALL_AFTER_DATA)) {
            MailSendResult result = senderFor(server.port(), false).send(RECIPIENT, "Konu", "Gövde");
            assertThat(server.receivedBodies()).hasSize(1);
            assertThat(result.outcome()).isEqualTo(MailOutcome.AMBIGUOUS);
        }
    }

    @Test
    void unconfiguredTransportIsTransientWithoutConnecting() throws IOException {
        AccountMailProperties account = new AccountMailProperties(); // disabled
        var provider = new StaticListableBeanFactory().getBeanProvider(JavaMailSender.class);
        SmtpMailSender sender = new SmtpMailSender(provider, account, new MockEnvironment());
        assertThat(sender.ready()).isFalse();
        assertThat(sender.send(RECIPIENT, "k", "g").outcome()).isEqualTo(MailOutcome.TRANSIENT_FAILURE);
    }
}
