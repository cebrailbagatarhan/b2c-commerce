package com.harf29.commerce.productreview;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "product-review")
public class ProductReviewProperties {
    private int maxReviewsPerWindow = 5;
    private int maxPendingPerAccount = 10;

    public int getMaxReviewsPerWindow() { return maxReviewsPerWindow; }
    public void setMaxReviewsPerWindow(int value) { this.maxReviewsPerWindow = value; }
    public int getMaxPendingPerAccount() { return maxPendingPerAccount; }
    public void setMaxPendingPerAccount(int value) { this.maxPendingPerAccount = value; }
}
