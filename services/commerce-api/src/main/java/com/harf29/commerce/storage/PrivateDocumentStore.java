package com.harf29.commerce.storage;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Port for private (never public, never CDN) documents: invoices, carrier labels, export files. Keys are opaque,
 * deterministic strings built by {@link PrivateDocumentKeys}; callers never hand out URLs - downloads are streamed
 * through the API after authorisation and audit.
 */
public interface PrivateDocumentStore {
    /** Value stored in {@code storage_backend} columns: {@code database} or {@code s3}. */
    String backend();

    /** Writes (or overwrites) the object; {@code size} must equal the number of bytes in {@code content}. */
    void put(String key, String contentType, InputStream content, long size);

    default void put(String key, String contentType, byte[] content) {
        put(key, contentType, new ByteArrayInputStream(content), content.length);
    }

    Optional<byte[]> get(String key);

    /** Idempotent: deleting a missing object is not an error. */
    void delete(String key);

    boolean exists(String key);

    /** One stored object as seen by a listing; {@code key} is the logical key (store prefix already removed). */
    record StoredObject(String key, Instant lastModified) {}

    /** One page of a listing; {@code nextToken} is null on the last page. */
    record ListPage(List<StoredObject> objects, String nextToken) {}

    /**
     * Lists stored objects, one page at a time ({@code token} null for the first page). Only the S3 store is
     * listable; objects whose key is not a valid private document key are never returned.
     */
    default ListPage list(String token, int pageSize) {
        throw new UnsupportedOperationException("This private document store cannot be listed.");
    }
}
