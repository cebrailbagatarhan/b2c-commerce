package com.harf29.commerce.salesfeed;

import com.harf29.commerce.brand.BrandProperties;
import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Shopping-channel feed settings. The feed is OFF unless explicitly enabled AND a valid public base URL is
 * configured; there is deliberately no default base URL, so a feed can never advertise a wrong host.
 */
@Component
@ConfigurationProperties(prefix = "feed")
public class FeedProperties {
    private boolean googleMerchantEnabled;
    private String publicBaseUrl = "";
    private String googleMerchantToken = "";
    private int cacheSeconds = 900;
    private int maxItems = 50000;
    private String storeName = BrandProperties.DEFAULT_BRAND_NAME;

    public boolean isGoogleMerchantEnabled() { return googleMerchantEnabled; }
    public void setGoogleMerchantEnabled(boolean value) { this.googleMerchantEnabled = value; }
    public String getPublicBaseUrl() { return publicBaseUrl; }
    public void setPublicBaseUrl(String value) { this.publicBaseUrl = value == null ? "" : value; }
    public String getGoogleMerchantToken() { return googleMerchantToken; }
    public void setGoogleMerchantToken(String value) { this.googleMerchantToken = value == null ? "" : value.trim(); }
    public int getCacheSeconds() { return Math.max(60, Math.min(cacheSeconds, 86400)); }
    public void setCacheSeconds(int value) { this.cacheSeconds = value; }
    public int getMaxItems() { return Math.max(1, Math.min(maxItems, 200000)); }
    public void setMaxItems(int value) { this.maxItems = value; }
    public String getStoreName() { return storeName == null || storeName.isBlank() ? BrandProperties.DEFAULT_BRAND_NAME : storeName.trim(); }
    public void setStoreName(String value) { this.storeName = value; }

    /** Origin (scheme://host[:port]) without trailing slash, or null when unset/invalid. Paths are dropped. */
    public String resolvedBaseUrl() {
        String raw = publicBaseUrl == null ? "" : publicBaseUrl.trim();
        if (raw.isEmpty()) return null;
        try {
            URI uri = URI.create(raw);
            String scheme = uri.getScheme();
            if (uri.getHost() == null || scheme == null) return null;
            if (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http")) return null;
            if (uri.getUserInfo() != null) return null;
            return scheme.toLowerCase(java.util.Locale.ROOT) + "://" + uri.getRawAuthority();
        } catch (IllegalArgumentException error) {
            return null;
        }
    }

    public boolean isGoogleMerchantActive() { return googleMerchantEnabled && resolvedBaseUrl() != null; }
}
