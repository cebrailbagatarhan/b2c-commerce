package com.harf29.commerce.catalog.media;

import java.io.InputStream;

public record CatalogImageUpload(
    String contentType,
    long byteSize,
    int width,
    int height,
    InputStream content
) {
    public CatalogImageUpload {
        if (content == null) {
            throw new IllegalArgumentException("Image content is required.");
        }
    }
}
