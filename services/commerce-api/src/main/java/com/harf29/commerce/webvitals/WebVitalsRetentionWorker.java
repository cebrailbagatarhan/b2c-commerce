package com.harf29.commerce.webvitals;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes web-vitals histogram rows older than {@code webvitals.retention.days}. A plain delete by
 * hour is idempotent and safe on several instances (a concurrent delete simply finds nothing).
 */
@Component
@ConditionalOnProperty(prefix = "webvitals.retention", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WebVitalsRetentionWorker {
    private static final Logger log = LoggerFactory.getLogger(WebVitalsRetentionWorker.class);

    private final WebVitalsService service;
    private final WebVitalsProperties properties;

    public WebVitalsRetentionWorker(WebVitalsService service, WebVitalsProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @Scheduled(
        fixedDelayString = "${webvitals.retention.poll-delay-ms:21600000}",
        initialDelayString = "${webvitals.retention.initial-delay-ms:300000}"
    )
    public void purge() {
        try {
            int deleted = service.purgeOlderThanDays(properties.getRetention().getDays());
            if (deleted > 0) log.info("Deleted {} web-vitals histogram rows older than {} days", deleted, properties.getRetention().getDays());
        } catch (RuntimeException failure) {
            log.warn("Web-vitals retention cleanup failed: {}", failure.getMessage());
        }
    }
}
