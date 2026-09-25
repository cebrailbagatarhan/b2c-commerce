package com.harf29.commerce.catalog.sync;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record CatalogSyncJobPayload(CatalogSyncMode mode) {
    private static final Pattern MODE = Pattern.compile("\\\"mode\\\"\\\\s*:\\\\s*\\\"(FULL|DELTA)\\\"");

    public CatalogSyncJobPayload {
        if (mode == null) {
            throw new IllegalArgumentException("mode is required.");
        }
    }

    public String toJson() {
        return "{\"mode\":\"" + mode.name() + "\"}";
    }

    public static CatalogSyncJobPayload fromJson(String json) {
        Matcher matcher = MODE.matcher(json == null ? "" : json);
        if (!matcher.find()) {
            throw new CatalogSyncException("Invalid catalog sync job payload.");
        }
        return new CatalogSyncJobPayload(CatalogSyncMode.valueOf(matcher.group(1)));
    }
}
