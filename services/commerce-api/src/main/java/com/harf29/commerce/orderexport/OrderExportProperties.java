package com.harf29.commerce.orderexport;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "order-export")
public class OrderExportProperties {
    /** disabled (default) or fake. A real Netsis adapter is not implemented yet. */
    private String provider = "disabled";
    private boolean workerEnabled;
    private int batchSize = 10;
    private int maxAttempts = 10;
    private int leaseSeconds = 120;
    private int backoffBaseSeconds = 30;
    private int backoffMaxSeconds = 3600;

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public boolean isWorkerEnabled() { return workerEnabled; }
    public void setWorkerEnabled(boolean workerEnabled) { this.workerEnabled = workerEnabled; }
    public int getBatchSize() { return batchSize; }
    public void setBatchSize(int batchSize) { this.batchSize = batchSize; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public int getLeaseSeconds() { return leaseSeconds; }
    public void setLeaseSeconds(int leaseSeconds) { this.leaseSeconds = leaseSeconds; }
    public int getBackoffBaseSeconds() { return backoffBaseSeconds; }
    public void setBackoffBaseSeconds(int value) { this.backoffBaseSeconds = value; }
    public int getBackoffMaxSeconds() { return backoffMaxSeconds; }
    public void setBackoffMaxSeconds(int value) { this.backoffMaxSeconds = value; }
}
