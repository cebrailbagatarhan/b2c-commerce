package com.harf29.commerce.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "notification")
public class NotificationProperties {
    private boolean workerEnabled;
    private int batchSize = 20;
    private int maxAttempts = 8;
    private int baseBackoffSeconds = 30;
    private int maxBackoffSeconds = 3600;

    public boolean isWorkerEnabled() { return workerEnabled; }
    public void setWorkerEnabled(boolean workerEnabled) { this.workerEnabled = workerEnabled; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public int getBaseBackoffSeconds() { return baseBackoffSeconds; }
    public void setBaseBackoffSeconds(int value) { this.baseBackoffSeconds = value; }
    public int getMaxBackoffSeconds() { return maxBackoffSeconds; }
    public void setMaxBackoffSeconds(int value) { this.maxBackoffSeconds = value; }
}
