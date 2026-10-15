package com.harf29.commerce.recommendation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Scheduled recompute. Does nothing unless {@code recommendations.job-enabled=true} (default off). */
@Component
public class RecommendationJob {
    private static final Logger log = LoggerFactory.getLogger(RecommendationJob.class);

    private final RecommendationProperties properties;
    private final RecommendationService service;

    public RecommendationJob(RecommendationProperties properties, RecommendationService service) {
        this.properties = properties;
        this.service = service;
    }

    @Scheduled(
        fixedDelayString = "${recommendations.job-interval-ms:21600000}",
        initialDelayString = "${recommendations.job-initial-delay-ms:300000}")
    public void run() {
        if (!properties.isJobEnabled()) return;
        try {
            service.recompute(null, "SCHEDULED");
        } catch (RuntimeException exception) {
            // The failed run is already recorded by the service; the next tick retries.
            log.warn("Co-purchase recompute failed: {}", exception.getClass().getSimpleName());
        }
    }
}
