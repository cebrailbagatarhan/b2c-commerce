package com.harf29.commerce.catalog.media;

import java.util.Set;

public final class CatalogImageValidator {
    public static final long DEFAULT_MAX_BYTES = 10L * 1024L * 1024L;
    private static final Set<String> ALLOWED_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    private final long maxBytes;

    public CatalogImageValidator(long maxBytes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive.");
        }
        this.maxBytes = maxBytes;
    }

    public void validate(CatalogImageUpload upload) {
        if (!ALLOWED_TYPES.contains(upload.contentType())) {
            throw new IllegalArgumentException("Unsupported image type: " + upload.contentType());
        }
        if (upload.byteSize() <= 0 || upload.byteSize() > maxBytes) {
            throw new IllegalArgumentException("Image byte size is outside the allowed range.");
        }
        if (upload.width() <= 0 || upload.height() <= 0) {
            throw new IllegalArgumentException("Image dimensions must be positive.");
        }
    }
}
