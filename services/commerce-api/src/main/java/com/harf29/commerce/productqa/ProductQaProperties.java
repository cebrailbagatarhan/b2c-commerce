package com.harf29.commerce.productqa;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "product-qa")
public class ProductQaProperties {
    private int maxQuestionsPerWindow = 5;
    private int maxPendingPerAccount = 10;

    public int getMaxQuestionsPerWindow() { return maxQuestionsPerWindow; }
    public void setMaxQuestionsPerWindow(int value) { this.maxQuestionsPerWindow = value; }
    public int getMaxPendingPerAccount() { return maxPendingPerAccount; }
    public void setMaxPendingPerAccount(int value) { this.maxPendingPerAccount = value; }
}
