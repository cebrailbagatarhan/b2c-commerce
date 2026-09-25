package com.harf29.commerce.checkout;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "checkout")
public class CheckoutProperties {
    private String termsVersion = "UNCONFIGURED";
    private int draftTtlHours = 24;

    public String getTermsVersion() {
        return termsVersion;
    }

    public void setTermsVersion(String termsVersion) {
        this.termsVersion = termsVersion;
    }

    public int getDraftTtlHours() {
        return draftTtlHours;
    }

    public void setDraftTtlHours(int draftTtlHours) {
        this.draftTtlHours = draftTtlHours;
    }

    public boolean termsConfigured() {
        return termsVersion != null
            && !termsVersion.isBlank()
            && !"UNCONFIGURED".equalsIgnoreCase(termsVersion.trim());
    }
}
