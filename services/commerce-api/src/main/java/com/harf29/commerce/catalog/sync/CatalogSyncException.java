package com.harf29.commerce.catalog.sync;

public class CatalogSyncException extends RuntimeException {
    public CatalogSyncException(String message) {
        super(message);
    }

    public CatalogSyncException(String message, Throwable cause) {
        super(message, cause);
    }
}
