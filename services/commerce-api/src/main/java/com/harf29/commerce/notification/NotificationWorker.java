package com.harf29.commerce.notification;

import com.harf29.commerce.mail.MailSendResult;
import com.harf29.commerce.mail.MailSender;
import com.harf29.commerce.notification.NotificationOutboxRepository.OutboxItem;
import com.harf29.commerce.notification.NotificationTemplateService.RenderedNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class NotificationWorker {
    private static final Logger log = LoggerFactory.getLogger(NotificationWorker.class);

    private final NotificationProperties properties;
    private final NotificationQueueService queue;
    private final NotificationTemplateService templates;
    private final MailSender mail;

    public NotificationWorker(
        NotificationProperties properties,
        NotificationQueueService queue,
        NotificationTemplateService templates,
        MailSender mail
    ) {
        this.properties = properties;
        this.queue = queue;
        this.templates = templates;
        this.mail = mail;
    }

    @Scheduled(fixedDelayString = "${notification.worker-delay-ms:5000}")
    public void run() {
        if (!properties.isWorkerEnabled()) return;

        queue.recoverStale();
        int limit = Math.max(1, Math.min(properties.getBatchSize(), 100));

        for (int i = 0; i < limit; i++) {
            OutboxItem item = queue.claim();
            if (item == null) return;

            RenderedNotification rendered;
            try {
                rendered = templates.render(item);
                // Committed before the provider call: if we crash or cannot mark SENT afterwards,
                // recovery sees the marker and holds the row as UNKNOWN_DELIVERY instead of resending.
                if (!queue.beginDelivery(item.id())) continue;
            } catch (RuntimeException exception) {
                queue.failed(item, NotificationQueueService.sanitizeError(exception));
                continue;
            }

            MailSendResult result;
            try {
                result = mail.send(item.recipientEmail(), rendered.subject(), rendered.text());
            } catch (RuntimeException exception) {
                // A sender that throws instead of classifying: the message may have left.
                result = MailSendResult.ambiguous(NotificationQueueService.sanitizeError(exception));
            }

            switch (result.outcome()) {
                case DELIVERED_TO_PROVIDER -> markSent(item.id());
                case TRANSIENT_FAILURE -> queue.failed(item, describe(result));
                case PERMANENT_FAILURE -> queue.deadLetter(item, describe(result));
                // Never resent automatically: an operator decides on /bildirimler.
                case AMBIGUOUS -> queue.unknownDelivery(item, describe(result));
            }
        }
    }

    private static String describe(MailSendResult result) {
        String detail = result.detail() == null ? "" : ": " + result.detail();
        return NotificationQueueService.maskEmails(result.outcome() + detail);
    }

    private void markSent(long id) {
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                queue.sent(id);
                return;
            } catch (RuntimeException exception) {
                log.error("Notification {} was sent but could not be marked as sent (try {}): {}",
                    id, attempt, exception.getClass().getSimpleName());
            }
        }
        // The mail already left; never schedule a retry. The row stays PROCESSING with its delivery
        // marker, and recoverStale() moves it to UNKNOWN_DELIVERY for a manual decision.
    }
}
