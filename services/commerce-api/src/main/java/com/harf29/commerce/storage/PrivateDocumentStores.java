package com.harf29.commerce.storage;

import java.util.Optional;

/**
 * Chooses the store for new documents ({@link #active()}) and resolves the store of an existing row by its
 * {@code storage_backend} value ({@link #forBackend(String)}), so rows written earlier stay readable after the
 * configured backend changes (including a roll-back from s3 to database).
 */
public final class PrivateDocumentStores {
    private final PrivateDocumentStore database;
    private final PrivateDocumentStore s3;
    private final String activeBackend;

    public PrivateDocumentStores(PrivateDocumentStore database, PrivateDocumentStore s3, String activeBackend) {
        this.database = database;
        this.s3 = s3;
        this.activeBackend = activeBackend == null ? DatabasePrivateDocumentStore.BACKEND : activeBackend;
        if (!DatabasePrivateDocumentStore.BACKEND.equals(this.activeBackend) && !S3PrivateDocumentStore.BACKEND.equals(this.activeBackend)) {
            throw new IllegalStateException("private-documents.backend must be 'database' or 's3'.");
        }
        if (S3PrivateDocumentStore.BACKEND.equals(this.activeBackend) && s3 == null) {
            throw new IllegalStateException("private-documents.backend=s3 requires private-documents.s3.enabled=true and a bucket.");
        }
    }

    public PrivateDocumentStore active() {
        return forBackend(activeBackend);
    }

    public boolean activeIsInline() {
        return DatabasePrivateDocumentStore.BACKEND.equals(activeBackend);
    }

    public Optional<PrivateDocumentStore> s3IfConfigured() {
        return Optional.ofNullable(s3);
    }

    public PrivateDocumentStore forBackend(String backend) {
        if (DatabasePrivateDocumentStore.BACKEND.equals(backend)) return database;
        if (S3PrivateDocumentStore.BACKEND.equals(backend)) {
            if (s3 == null) throw new IllegalStateException("S3 private document store is not configured.");
            return s3;
        }
        throw new IllegalStateException("Unknown private document backend.");
    }
}
