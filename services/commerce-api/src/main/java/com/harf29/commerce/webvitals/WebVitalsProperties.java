package com.harf29.commerce.webvitals;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Field web vitals ingest (N20). Overridable with environment variables, see ORTAM_DEGISKENLERI.md. */
@Component
@ConfigurationProperties(prefix = "webvitals")
public class WebVitalsProperties {
    /** When false the ingest endpoint answers 204 and stores nothing. */
    private boolean enabled = true;
    /** Requests per client address and minute (per API instance, in memory). */
    private int maxRequestsPerMinutePerClient = 30;
    /** Requests per minute across all clients (per API instance): protects the database from floods. */
    private int maxRequestsPerMinuteGlobal = 3000;
    /** Largest accepted request body in bytes. */
    private int maxBodyBytes = 4096;
    /** Samples accepted per request (one page view reports at most five metrics). */
    private int maxSamplesPerRequest = 8;
    private final Retention retention = new Retention();

    public static class Retention {
        private boolean enabled = true;
        private int days = 30;
        private long pollDelayMs = 6L * 60 * 60 * 1000;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean value) { this.enabled = value; }
        public int getDays() { return days; }
        public void setDays(int value) { this.days = value; }
        public long getPollDelayMs() { return pollDelayMs; }
        public void setPollDelayMs(long value) { this.pollDelayMs = value; }
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean value) { this.enabled = value; }
    public int getMaxRequestsPerMinutePerClient() { return maxRequestsPerMinutePerClient; }
    public void setMaxRequestsPerMinutePerClient(int value) { this.maxRequestsPerMinutePerClient = value; }
    public int getMaxRequestsPerMinuteGlobal() { return maxRequestsPerMinuteGlobal; }
    public void setMaxRequestsPerMinuteGlobal(int value) { this.maxRequestsPerMinuteGlobal = value; }
    public int getMaxBodyBytes() { return maxBodyBytes; }
    public void setMaxBodyBytes(int value) { this.maxBodyBytes = value; }
    public int getMaxSamplesPerRequest() { return maxSamplesPerRequest; }
    public void setMaxSamplesPerRequest(int value) { this.maxSamplesPerRequest = value; }
    public Retention getRetention() { return retention; }
}
