package com.harf29.commerce.pricealert;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "price-alert")
public class PriceAlertProperties {
    private boolean workerEnabled;
    private int batchSize = 20;
    private int maxActivePerAccount = 50;
    private int maxRequestsPerWindow = 30;
    private int maxAttempts = 8;
    private int leaseSeconds = 120;

    public boolean isWorkerEnabled() { return workerEnabled; }
    public void setWorkerEnabled(boolean workerEnabled) { this.workerEnabled = workerEnabled; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public int getMaxActivePerAccount() { return maxActivePerAccount; }
    public void setMaxActivePerAccount(int value) { this.maxActivePerAccount = value; }
    public int getMaxRequestsPerWindow() { return maxRequestsPerWindow; }
    public void setMaxRequestsPerWindow(int value) { this.maxRequestsPerWindow = value; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public int getLeaseSeconds() { return leaseSeconds; }
    public void setLeaseSeconds(int leaseSeconds) { this.leaseSeconds = leaseSeconds; }
}
