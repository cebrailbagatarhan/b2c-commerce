package com.harf29.commerce.account;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "account.mail")
public class AccountMailProperties {
    private boolean enabled;
    private String from = "";
    private String storefrontBaseUrl = "";

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getFrom() { return from; }
    public void setFrom(String from) { this.from = from == null ? "" : from.trim(); }
    public String getStorefrontBaseUrl() { return storefrontBaseUrl; }
    public void setStorefrontBaseUrl(String storefrontBaseUrl) {
        this.storefrontBaseUrl = storefrontBaseUrl == null ? "" : storefrontBaseUrl.trim();
    }

    public boolean configured() {
        return enabled
            && !from.isBlank()
            && storefrontBaseUrl.startsWith("https://");
    }
}
