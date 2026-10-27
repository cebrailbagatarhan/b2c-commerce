package com.harf29.commerce.invoicing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "invoicing")
public class InvoiceProperties {
    /** disabled (default) or fake. No real e-fatura/e-arşiv adapter is implemented yet. */
    private String provider = "disabled";
    /** When true a document job is queued as soon as the invoice preparation is ready after payment. */
    private boolean autoIssue;
    /**
     * When true a RETURN credit document job is queued as soon as a return refund SUCCEEDS and its sales
     * invoice is already ISSUED. Off by default; staff issue from /faturalar otherwise. Cancellation
     * documents are never created automatically.
     */
    private boolean creditAutoIssue;
    private boolean workerEnabled;
    private int batchSize = 10;
    private int maxAttempts = 10;
    private int leaseSeconds = 120;
    private int backoffBaseSeconds = 30;
    private int backoffMaxSeconds = 3600;
    /** Upper bound for one stored document file; larger provider files are refused, never truncated. */
    private int maxDocumentBytes = 5 * 1024 * 1024;

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public boolean isAutoIssue() { return autoIssue; }
    public void setAutoIssue(boolean autoIssue) { this.autoIssue = autoIssue; }
    public boolean isCreditAutoIssue() { return creditAutoIssue; }
    public void setCreditAutoIssue(boolean creditAutoIssue) { this.creditAutoIssue = creditAutoIssue; }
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
    public int getMaxDocumentBytes() { return maxDocumentBytes; }
    public void setMaxDocumentBytes(int value) { this.maxDocumentBytes = value; }
}
