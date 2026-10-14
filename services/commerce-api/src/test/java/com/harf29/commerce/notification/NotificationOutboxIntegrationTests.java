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
            set available_at = now() - interval '1 hour'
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
                    set available_at = now() - interval '1 hour'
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

    @Test
    void staleRowThatReachedTheProviderStepBecomesUnknownDeliveryAndIsNeverAutoResent() {
        outbox.enqueue("event-unknown", null, "customer@example.test", "ORDER_PAID", "{\"orderKey\":\"o\"}");
        var item = queue.claim();
        assertThat(queue.beginDelivery(item.id())).isTrue();
        // A second marker attempt (e.g. a duplicate worker) must not pass.
        assertThat(queue.beginDelivery(item.id())).isFalse();
        age(item.id());

        assertThat(queue.recoverStale()).isEqualTo(1);

        var row = outbox.recent(10).getFirst();
        assertThat(row.status()).isEqualTo("UNKNOWN_DELIVERY");
        assertThat(row.deliveryAttemptedAt()).isNotNull();
        assertThat(row.lastError()).contains("unknown");
        // Not claimable, not touched by later recovery runs, not covered by the generic retry.
        assertThat(queue.claim()).isNull();
        assertThat(queue.recoverStale()).isZero();
        assertThat(outbox.manualRetry(item.id())).isFalse();
    }

    @Test
    void staleRowWithoutProviderMarkerStillRetriesAutomatically() {
        outbox.enqueue("event-nomark", null, "customer@example.test", "ORDER_PAID", "{}");
        var item = queue.claim();
        age(item.id());

        assertThat(queue.recoverStale()).isEqualTo(1);

        assertThat(outbox.recent(10).getFirst().status()).isEqualTo("RETRY");
        assertThat(queue.claim()).isNotNull();
    }

    @Test
    void beginDeliveryRefusesRowsRecoveryAlreadyTookBack() {
        outbox.enqueue("event-raced", null, "customer@example.test", "ORDER_PAID", "{}");
        var item = queue.claim();
        age(item.id());
        queue.recoverStale();
        assertThat(queue.beginDelivery(item.id())).isFalse();
    }

    @Test
    void clearFailureClearsTheMarkerSoRetriesStayAutomatic() {
        outbox.enqueue("event-fail", null, "customer@example.test", "ORDER_PAID", "{}");
        var item = queue.claim();
        assertThat(queue.beginDelivery(item.id())).isTrue();
        queue.failed(item, "smtp refused");

        var row = outbox.recent(10).getFirst();
        assertThat(row.status()).isEqualTo("RETRY");
        assertThat(row.deliveryAttemptedAt()).isNull();
        jdbc.update("update notification_outbox set available_at = now() - interval '1 hour'");
        var again = queue.claim();
        assertThat(again).isNotNull();
        assertThat(queue.beginDelivery(again.id())).isTrue();
    }

    @Test
    void operatorDecisionResendsOrConfirmsAndOnlyForUnknownRows() {
        outbox.enqueue("event-decide-1", null, "a@example.test", "ORDER_PAID", "{\"orderKey\":\"o1\"}");
        outbox.enqueue("event-decide-2", null, "b@example.test", "ORDER_PAID", "{\"orderKey\":\"o2\"}");
        var first = queue.claim();
        var second = queue.claim();
        for (var item : java.util.List.of(first, second)) {
            queue.beginDelivery(item.id());
            age(item.id());
        }
        queue.recoverStale();

        assertThat(queue.resolveUnknown(first.id(), true)).isTrue();
        var resend = outbox.recent(10).stream().filter(i -> i.id() == first.id()).findFirst().orElseThrow();
        assertThat(resend.status()).isEqualTo("RETRY");
        assertThat(resend.deliveryAttemptedAt()).isNull();
        assertThat(queue.claim().id()).isEqualTo(first.id());

        assertThat(queue.resolveUnknown(second.id(), false)).isTrue();
        var confirmed = outbox.recent(10).stream().filter(i -> i.id() == second.id()).findFirst().orElseThrow();
        assertThat(confirmed.status()).isEqualTo("SENT");
        assertThat(confirmed.sentAt()).isNotNull();
        assertThat(confirmed.payloadJson()).isEqualTo("{}");

        // Decisions are single-use: neither row is UNKNOWN_DELIVERY any more.
        assertThat(queue.resolveUnknown(first.id(), true)).isFalse();
        assertThat(queue.resolveUnknown(second.id(), false)).isFalse();
    }

    private void age(long id) {
        jdbc.update("update notification_outbox set locked_at = now() - interval '10 minutes' where id = ?", id);
    }
}
