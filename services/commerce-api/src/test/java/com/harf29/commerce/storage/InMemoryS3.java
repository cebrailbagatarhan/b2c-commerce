package com.harf29.commerce.storage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.S3Object;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

/**
 * Lightweight in-process S3 double (the media tests use a Mockito mock; there is no MinIO container in tests).
 * Keeps {@code bucket/key -> bytes} and records every put request so tests can assert headers.
 */
public final class InMemoryS3 {
    public final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    public final List<PutObjectRequest> puts = new ArrayList<>();
    /** When true, reads return altered bytes - simulates a corrupt copy for the verification test. */
    public volatile boolean corruptReads;
    /** Last-modified time per {@code bucket/key}; objects written by put get now, tests may backdate them. */
    public final Map<String, java.time.Instant> modified = new ConcurrentHashMap<>();
    /** Keys (full {@code bucket/key}) whose delete throws, for the retry tests. */
    public final java.util.Set<String> failDeletes = ConcurrentHashMap.newKeySet();
    public final S3Client client = mock(S3Client.class);

    public InMemoryS3() {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(inv -> {
            PutObjectRequest request = inv.getArgument(0);
            RequestBody body = inv.getArgument(1);
            try (var in = body.contentStreamProvider().newStream()) {
                objects.put(request.bucket() + "/" + request.key(), in.readAllBytes());
                modified.put(request.bucket() + "/" + request.key(), java.time.Instant.now());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            puts.add(request);
            return PutObjectResponse.builder().build();
        });
        when(client.getObjectAsBytes(any(GetObjectRequest.class))).thenAnswer(inv -> {
            GetObjectRequest request = inv.getArgument(0);
            byte[] bytes = objects.get(request.bucket() + "/" + request.key());
            if (bytes == null) throw NoSuchKeyException.builder().message("missing").build();
            if (corruptReads) {
                bytes = bytes.clone();
                bytes[0] ^= 0x7f;
            }
            return ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), bytes);
        });
        when(client.deleteObject(any(DeleteObjectRequest.class))).thenAnswer(inv -> {
            DeleteObjectRequest request = inv.getArgument(0);
            if (failDeletes.contains(request.bucket() + "/" + request.key())) throw new IllegalStateException("delete failed");
            objects.remove(request.bucket() + "/" + request.key());
            modified.remove(request.bucket() + "/" + request.key());
            return DeleteObjectResponse.builder().build();
        });
        when(client.headObject(any(HeadObjectRequest.class))).thenAnswer(inv -> {
            HeadObjectRequest request = inv.getArgument(0);
            if (!objects.containsKey(request.bucket() + "/" + request.key())) {
                throw NoSuchKeyException.builder().message("missing").build();
            }
            return HeadObjectResponse.builder().build();
        });

        when(client.listObjectsV2(any(ListObjectsV2Request.class))).thenAnswer(inv -> {
            ListObjectsV2Request request = inv.getArgument(0);
            String bucketPrefix = request.bucket() + "/";
            String prefix = request.prefix() == null ? "" : request.prefix();
            List<String> all = objects.keySet().stream()
                .filter(k -> k.startsWith(bucketPrefix + prefix))
                .map(k -> k.substring(bucketPrefix.length()))
                .sorted()
                .toList();
            String after = request.continuationToken();
            int max = request.maxKeys() == null ? 1000 : request.maxKeys();
            List<String> rest = after == null ? all : all.stream().filter(k -> k.compareTo(after) > 0).toList();
            List<String> page = rest.subList(0, Math.min(max, rest.size()));
            boolean truncated = rest.size() > page.size();
            return ListObjectsV2Response.builder()
                .contents(page.stream().map(k -> S3Object.builder().key(k)
                    .lastModified(modified.getOrDefault(bucketPrefix + k, java.time.Instant.now())).build()).toList())
                .isTruncated(truncated)
                .nextContinuationToken(truncated ? page.getLast() : null)
                .build();
        });
    }
}
