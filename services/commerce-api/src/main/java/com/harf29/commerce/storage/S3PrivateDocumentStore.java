package com.harf29.commerce.storage;

import java.io.InputStream;
import java.util.Optional;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * Backend {@code s3}: an S3-compatible bucket that is private (no ACL is ever set, no public URL is ever built)
 * and encrypted at rest with a server-side-encryption header. Separate from the public media bucket.
 */
public final class S3PrivateDocumentStore implements PrivateDocumentStore, AutoCloseable {
    public static final String BACKEND = "s3";

    private final S3Client s3;
    private final String bucket;
    private final String prefix;
    private final ServerSideEncryption sse;
    private final String kmsKeyId;

    /** {@code sse} may be {@code null} only for local stacks whose server has no encryption configured. */
    public S3PrivateDocumentStore(S3Client s3, String bucket, String prefix, ServerSideEncryption sse, String kmsKeyId) {
        this.s3 = s3;
        if (bucket == null || bucket.isBlank()) throw new IllegalArgumentException("bucket is required.");
        this.bucket = bucket;
        String p = prefix == null ? "" : prefix.trim();
        while (p.startsWith("/")) p = p.substring(1);
        if (!p.isEmpty() && !p.endsWith("/")) p = p + "/";
        this.prefix = p;
        this.sse = sse;
        this.kmsKeyId = kmsKeyId == null || kmsKeyId.isBlank() ? null : kmsKeyId;
    }

    @Override
    public String backend() {
        return BACKEND;
    }

    private String objectKey(String key) {
        return prefix + PrivateDocumentKeys.validate(key);
    }

    @Override
    public void put(String key, String contentType, InputStream content, long size) {
        PutObjectRequest.Builder request = PutObjectRequest.builder()
            .bucket(bucket)
            .key(objectKey(key))
            .contentType(contentType)
            .contentLength(size)
            .cacheControl("private, no-store");
        if (sse != null) {
            request.serverSideEncryption(sse);
            if (sse == ServerSideEncryption.AWS_KMS && kmsKeyId != null) request.ssekmsKeyId(kmsKeyId);
        }
        s3.putObject(request.build(), RequestBody.fromInputStream(content, size));
    }

    @Override
    public Optional<byte[]> get(String key) {
        try {
            return Optional.of(s3.getObjectAsBytes(GetObjectRequest.builder().bucket(bucket).key(objectKey(key)).build())
                .asByteArray());
        } catch (NoSuchKeyException missing) {
            return Optional.empty();
        }
    }

    @Override
    public void delete(String key) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(objectKey(key)).build());
    }

    @Override
    public boolean exists(String key) {
        try {
            s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(objectKey(key)).build());
            return true;
        } catch (NoSuchKeyException missing) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) return false;
            throw e;
        }
    }

    @Override
    public void close() {
        s3.close();
    }
}
