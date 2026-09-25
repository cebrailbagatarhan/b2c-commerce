package com.harf29.commerce.catalog.media;

import java.net.URI;

public final class CdnUrlPolicy {
    private final URI baseUri;

    public CdnUrlPolicy(String baseUrl) {
        URI parsed = URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/");
        if (!"https".equalsIgnoreCase(parsed.getScheme()) || parsed.getHost() == null) {
            throw new IllegalArgumentException("CDN base URL must be an absolute HTTPS URL.");
        }
        this.baseUri = parsed;
    }

    public URI publicUrl(String storageKey) {
        if (storageKey == null || storageKey.isBlank()
            || storageKey.startsWith("/")
            || storageKey.contains("..")
            || storageKey.contains("\\")) {
            throw new IllegalArgumentException("Unsafe storage key.");
        }
        return baseUri.resolve(storageKey);
    }
}
