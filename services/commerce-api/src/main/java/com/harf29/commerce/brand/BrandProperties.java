package com.harf29.commerce.brand;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Single source of truth for the store's public brand name (e-mails, documents, labels, sales feed,
 * TOTP issuer, review/Q&A reply author). Configured with {@code store.brand-name} (env {@code STORE_BRAND_NAME});
 * blank values fall back to {@link #DEFAULT_BRAND_NAME}. The real brand name is not decided yet.
 */
@Component
@ConfigurationProperties(prefix = "store")
public class BrandProperties {
    public static final String DEFAULT_BRAND_NAME = "Örnek Mağaza";

    private String brandName = DEFAULT_BRAND_NAME;

    public String getBrandName() {
        return brandName == null || brandName.isBlank() ? DEFAULT_BRAND_NAME : brandName.trim();
    }

    public void setBrandName(String value) { this.brandName = value; }
}
