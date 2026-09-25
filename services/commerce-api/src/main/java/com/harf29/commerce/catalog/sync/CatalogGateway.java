package com.harf29.commerce.catalog.sync;

public interface CatalogGateway {
    boolean configured();

    String source();

    CatalogSyncPage fetch(CatalogSyncRequest request);
}
