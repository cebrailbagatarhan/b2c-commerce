package com.harf29.commerce.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@Testcontainers
class NotificationOutboxIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("notification.worker-enabled", () -> "false");
        registry.add("notification.base-backoff-seconds", () -> "1");
        registry.add("notification.max-backoff-seconds", () -> "8");
        registry.add("notification.max-attempts", () -> "3");
    }

    @Autowired NotificationOutboxRepository outbox;
    @Autowired NotificationQueueService queue;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.update("delete from notification_outbox");
    }

    @Test
    void duplicateEventIsSingleLogicalNotificationAndRetrySurvivesWorkerCrash() {
        outbox.enqueue(
            "event-1",
            null,
            "customer@example.test",
            "ORDER_PAID",
            """
            {"orderKey":"ord-1","secret":"temporary"}
            """
        );
        outbox.enqueue(
            "event-1",
            null,
            "customer@example.test",
            "ORDER_PAID",
            """
            {"orderKey":"ord-1","secret":"duplicate"}
            """
        );

        assertThat(jdbc.queryForObject(
            "select count(*) from notification_outbox where event_key = 'event-1'",
            Long.class
        )).isEqualTo(1L);

        var first = queue.claim();
        assertThat(first).isNotNull();
        assertThat(first.attempts()).isEqualTo(1);
        queue.failed(first, "smtp temporarily unavailable");

        jdbc.update("""
            update notification_outbox
            set available_at = now() - interval '1 second'
            where id = ?
            """, first.id());

        var second = queue.claim();
        assertThat(second).isNotNull();
        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.attempts()).isEqualTo(2);

        jdbc.update("""
            update notification_outbox
            set status = 'PROCESSING',
                locked_at = now() - interval '10 minutes'
            where id = ?
            """, second.id());

        assertThat(queue.recoverStale()).isEqualTo(1);
        var recovered = queue.claim();
        assertThat(recovered).isNotNull();
        assertThat(recovered.attempts()).isEqualTo(3);

        queue.sent(recovered.id());

        var sent = outbox.recent(10).getFirst();
        assertThat(sent.status()).isEqualTo("SENT");
        assertThat(sent.sentAt()).isNotNull();
        assertThat(sent.payloadJson()).isEqualTo("{}");
        assertThat(sent.lastError()).isNull();
    }

    @Test
    void maxAttemptsMovesNotificationToDeadLetterState() {
        outbox.enqueue(
            "event-dead",
            null,
            "customer@example.test",
            "ORDER_PAID",
            """
            {"orderKey":"ord-dead"}
            """
        );

        for (int attempt = 1; attempt <= 3; attempt++) {
            var item = queue.claim();
            assertThat(item).isNotNull();
            queue.failed(item, "provider down");
            if (attempt < 3) {
                jdbc.update("""
                    update notification_outbox
                    set available_at = now() - interval '1 second'
                    where id = ?
                    """, item.id());
            }
        }

        var dead = outbox.recent(10).getFirst();
        assertThat(dead.status()).isEqualTo("DEAD");
        assertThat(dead.attempts()).isEqualTo(3);
    }

    @Test
    void staleProcessingRowWithExhaustedAttemptsBecomesDeadInsteadOfRetrying() {
        outbox.enqueue("event-stale-dead", null, "customer@example.test", "ORDER_PAID", "{}");
        jdbc.update("""
            update notification_outbox
            set status = 'PROCESSING', attempts = 3, locked_at = now() - interval '10 minutes'
            """);

        assertThat(queue.recoverStale()).isEqualTo(1);

        assertThat(outbox.recent(10).getFirst().status()).isEqualTo("DEAD");
        assertThat(queue.claim()).isNull();
    }

    @Test
    void persistedErrorsMaskEmailAddressesAndAreLengthCapped() {
        String text = NotificationQueueService.sanitizeError(new IllegalStateException(
            "550 5.1.1 <customer@example.test> rejected; also other.person+tag@mail.example.org"
        ));
        assertThat(text).startsWith("IllegalStateException: ")
            .doesNotContain("customer@example.test")
            .doesNotContain("other.person")
            .contains("[email]");

        assertThat(NotificationQueueService.sanitizeError(new RuntimeException("x".repeat(5000))).length())
            .isLessThanOrEqualTo(500);
    }
}
