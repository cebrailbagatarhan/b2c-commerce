package com.harf29.commerce.notification;

import com.harf29.commerce.account.AccountMailService;
import com.harf29.commerce.notification.NotificationOutboxRepository.OutboxItem;
import com.harf29.commerce.notification.NotificationTemplateService.RenderedNotification;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class NotificationWorker {
    private final NotificationProperties properties;
    private final NotificationQueueService queue;
    private final NotificationTemplateService templates;
    private final AccountMailService mail;

    public NotificationWorker(
        NotificationProperties properties,
        NotificationQueueService queue,
        NotificationTemplateService templates,
        AccountMailService mail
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

            try {
                RenderedNotification rendered = templates.render(item);
                mail.sendRaw(item.recipientEmail(), rendered.subject(), rendered.text());
                queue.sent(item.id());
            } catch (RuntimeException exception) {
                queue.failed(item, exception.getMessage());
            }
        }
    }
}
