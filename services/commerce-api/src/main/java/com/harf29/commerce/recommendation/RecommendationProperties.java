package com.harf29.commerce.recommendation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "recommendations")
public class RecommendationProperties {
    /** Hard k-anonymity floor. Configuration can raise the threshold but never lower it. */
    public static final int MIN_SUPPORT_FLOOR = 3;

    private boolean jobEnabled;
    private int minSupport = MIN_SUPPORT_FLOOR;
    private int windowDays = 365;
    private int maxOrderProducts = 30;
    private int perProductLimit = 20;
    private double minConfidence = 0.0;

    public boolean isJobEnabled() { return jobEnabled; }
    public void setJobEnabled(boolean jobEnabled) { this.jobEnabled = jobEnabled; }
    public int getMinSupport() { return Math.max(MIN_SUPPORT_FLOOR, minSupport); }
    public void setMinSupport(int minSupport) { this.minSupport = minSupport; }
    public int getWindowDays() { return Math.max(1, Math.min(windowDays, 3650)); }
    public void setWindowDays(int windowDays) { this.windowDays = windowDays; }
    public int getMaxOrderProducts() { return Math.max(2, Math.min(maxOrderProducts, 200)); }
    public void setMaxOrderProducts(int maxOrderProducts) { this.maxOrderProducts = maxOrderProducts; }
    /** Minimum P(B in order | A in order) for a pair to be stored; clamped to 0..1. Never affects the k floor. */
    public double getMinConfidence() { return Double.isNaN(minConfidence) ? 0.0 : Math.max(0.0, Math.min(minConfidence, 1.0)); }
    public void setMinConfidence(double minConfidence) { this.minConfidence = minConfidence; }
    public int getPerProductLimit() { return Math.max(1, Math.min(perProductLimit, 100)); }
    public void setPerProductLimit(int perProductLimit) { this.perProductLimit = perProductLimit; }
}
