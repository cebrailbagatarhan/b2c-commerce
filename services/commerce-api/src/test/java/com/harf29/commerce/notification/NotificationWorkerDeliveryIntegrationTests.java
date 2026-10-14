package com.harf29.commerce.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.harf29.commerce.mail.MailSendResult;
import com.harf29.commerce.mail.MailSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Drives the real worker with a fake mail provider through every delivery outcome. */
@SpringBootTest
@Testcontainers
class NotificationWorkerDeliveryIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("notification.worker-enabled", () -> "false");
        // The scheduled worker must not race the explicit run() calls below.
        registry.add("notification.worker-delay-ms", () -> "3600000");
        registry.add("notification.max-attempts", () -> "5");
    }

    @MockitoBean MailSender mail;
    @MockitoSpyBean NotificationQueueService queue;
    @Autowired NotificationWorker worker;
    @Autowired NotificationProperties properties;
    @Autowired NotificationOutboxRepository outbox;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        reset(mail, queue);
        when(mail.send(anyString(), anyString(), anyString())).thenReturn(MailSendResult.delivered());
        jdbc.update("delete from notification_outbox");
        outbox.enqueue("w-1", null, "customer@example.test", "PASSWORD_CHANGED", "{}");
        properties.setWorkerEnabled(true);
    }

    @AfterEach
    void stop() {
        properties.setWorkerEnabled(false);
    }

    @Test
    void successfulDeliveryIsMarkedAttemptedThenSent() {
        worker.run();

        verify(mail, times(1)).send(anyString(), anyString(), anyString());
        var row = outbox.recent(5).getFirst();
        assertThat(row.status()).isEqualTo("SENT");
        assertThat(row.sentAt()).isNotNull();
        assertThat(row.deliveryAttemptedAt()).isNotNull();
        assertThat(row.payloadJson()).isEqualTo("{}");
    }

    @Test
    void clearProviderFailureRetriesAndThenDeliversExactlyOnce() {
        when(mail.send(anyString(), anyString(), anyString())).thenReturn(MailSendResult.transientFailure("SMTP 450 temporary"));
        worker.run();

        var failed = outbox.recent(5).getFirst();
        assertThat(failed.status()).isEqualTo("RETRY");
        assertThat(failed.deliveryAttemptedAt()).isNull();
        assertThat(failed.lastError()).contains("TRANSIENT_FAILURE").contains("450");

        when(mail.send(anyString(), anyString(), anyString())).thenReturn(MailSendResult.delivered());
        jdbc.update("update notification_outbox set available_at = now() - interval '1 hour'");
        worker.run();

        assertThat(outbox.recent(5).getFirst().status()).isEqualTo("SENT");
        verify(mail, times(2)).send(anyString(), anyString(), anyString());
    }

    @Test
    void permanentFailureGoesStraightToDeadWithoutRetries() {
        when(mail.send(anyString(), anyString(), anyString())).thenReturn(MailSendResult.permanent("SMTP 550 rejected"));

        worker.run();
        jdbc.update("update notification_outbox set available_at = now() - interval '1 hour'");
        worker.run();

        var row = outbox.recent(5).getFirst();
        assertThat(row.status()).isEqualTo("DEAD");
        assertThat(row.attempts()).isEqualTo(1);
        assertThat(row.lastError()).contains("PERMANENT_FAILURE").contains("550");
        verify(mail, times(1)).send(anyString(), anyString(), anyString());
    }

    @Test
    void ambiguousOutcomeIsHeldAsUnknownDeliveryAndNeverResent() {
        when(mail.send(anyString(), anyString(), anyString()))
            .thenReturn(MailSendResult.ambiguous("delivery outcome unknown (SocketTimeoutException)"));

        worker.run();
        jdbc.update("update notification_outbox set available_at = now() - interval '1 hour'");
        worker.run();
        worker.run();

        var row = outbox.recent(5).getFirst();
        assertThat(row.status()).isEqualTo("UNKNOWN_DELIVERY");
        assertThat(row.deliveryAttemptedAt()).isNotNull();
        verify(mail, times(1)).send(anyString(), anyString(), anyString());
        // The operator can still decide afterwards.
        assertThat(queue.resolveUnknown(row.id(), true)).isTrue();
    }

    @Test
    void senderThatThrowsInsteadOfClassifyingIsTreatedAsAmbiguous() {
        when(mail.send(anyString(), anyString(), anyString())).thenThrow(new IllegalStateException("adapter bug for a@example.test"));

        worker.run();

        var row = outbox.recent(5).getFirst();
        assertThat(row.status()).isEqualTo("UNKNOWN_DELIVERY");
        assertThat(row.lastError()).doesNotContain("a@example.test");
        verify(mail, times(1)).send(anyString(), anyString(), anyString());
    }

    @Test
    void sentButNotMarkedRowIsHeldAsUnknownDeliveryAndNeverResent() {
        doThrow(new IllegalStateException("db connection lost")).when(queue).sent(anyLong());

        worker.run();

        verify(mail, times(1)).send(anyString(), anyString(), anyString());
        var stuck = outbox.recent(5).getFirst();
        assertThat(stuck.status()).isEqualTo("PROCESSING");
        assertThat(stuck.deliveryAttemptedAt()).isNotNull();

        // Minutes later the recovery inside the next worker passes must not resend.
        jdbc.update("update notification_outbox set locked_at = now() - interval '10 minutes'");
        worker.run();
        worker.run();

        assertThat(outbox.recent(5).getFirst().status()).isEqualTo("UNKNOWN_DELIVERY");
        verify(mail, times(1)).send(anyString(), anyString(), anyString());
    }

    @Test
    void crashBetweenMarkerAndProviderCallIsAlsoHeldAsUnknown() {
        // Simulates the process dying after the marker was committed and before/while sending.
        var item = queue.claim();
        assertThat(queue.beginDelivery(item.id())).isTrue();
        jdbc.update("update notification_outbox set locked_at = now() - interval '10 minutes'");

        worker.run();

        assertThat(outbox.recent(5).getFirst().status()).isEqualTo("UNKNOWN_DELIVERY");
        verifyNoInteractions(mail);
    }

    @Test
    void providerIsNotCalledWhenTheMarkerCannotBeCommitted() {
        doThrow(new IllegalStateException("db down")).when(queue).beginDelivery(anyLong());

        worker.run();

        // No marker -> no provider call; the failure goes down the normal retry path.
        verifyNoInteractions(mail);
        var row = outbox.recent(5).getFirst();
        assertThat(row.status()).isEqualTo("RETRY");
        assertThat(row.deliveryAttemptedAt()).isNull();
    }
}
