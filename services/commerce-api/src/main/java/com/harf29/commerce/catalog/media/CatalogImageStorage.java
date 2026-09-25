package com.harf29.commerce.catalog.media;

import java.net.URI;

public interface CatalogImageStorage {
    StoredCatalogImage store(long ownerId, CatalogImageUpload upload);

    record StoredCatalogImage(String storageKey, URI publicUrl) {}
}
