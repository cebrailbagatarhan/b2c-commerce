package com.harf29.commerce.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "payment")
public class PaymentProperties {
    /** disabled (default) or fake. A real provider adapter is not implemented yet. */
    private String provider = "disabled";
    private final Fake fake = new Fake();

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public Fake getFake() {
        return fake;
    }

    private final Refund refund = new Refund();

    public Refund getRefund() {
        return refund;
    }

    /** Refund execution worker (retry, timeout recovery, polling of pending refunds). */
    public static class Refund {
        private boolean workerEnabled;
        private int batchSize = 10;
        private int maxAttempts = 12;
        private int leaseSeconds = 120;
        private int backoffBaseSeconds = 30;
        private int backoffMaxSeconds = 3600;
        private int pendingPollSeconds = 60;

        public boolean isWorkerEnabled() { return workerEnabled; }
        public void setWorkerEnabled(boolean value) { this.workerEnabled = value; }
        public int getBatchSize() { return batchSize; }
        public void setBatchSize(int value) { this.batchSize = value; }
        public int getMaxAttempts() { return maxAttempts; }
        public void setMaxAttempts(int value) { this.maxAttempts = value; }
        public int getLeaseSeconds() { return leaseSeconds; }
        public void setLeaseSeconds(int value) { this.leaseSeconds = value; }
        public int getBackoffBaseSeconds() { return backoffBaseSeconds; }
        public void setBackoffBaseSeconds(int value) { this.backoffBaseSeconds = value; }
        public int getBackoffMaxSeconds() { return backoffMaxSeconds; }
        public void setBackoffMaxSeconds(int value) { this.backoffMaxSeconds = value; }
        public int getPendingPollSeconds() { return pendingPollSeconds; }
        public void setPendingPollSeconds(int value) { this.pendingPollSeconds = value; }
    }

    public static class Fake {
        private String webhookSecret = "";
        private int maxSkewSeconds = 300;

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }

        public int getMaxSkewSeconds() {
            return maxSkewSeconds;
        }

        public void setMaxSkewSeconds(int maxSkewSeconds) {
            this.maxSkewSeconds = maxSkewSeconds;
        }
    }
}
