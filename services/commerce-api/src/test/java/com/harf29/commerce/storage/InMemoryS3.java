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
    public final S3Client client = mock(S3Client.class);

    public InMemoryS3() {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenAnswer(inv -> {
            PutObjectRequest request = inv.getArgument(0);
            RequestBody body = inv.getArgument(1);
            try (var in = body.contentStreamProvider().newStream()) {
                objects.put(request.bucket() + "/" + request.key(), in.readAllBytes());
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
            objects.remove(request.bucket() + "/" + request.key());
            return DeleteObjectResponse.builder().build();
        });
        when(client.headObject(any(HeadObjectRequest.class))).thenAnswer(inv -> {
            HeadObjectRequest request = inv.getArgument(0);
            if (!objects.containsKey(request.bucket() + "/" + request.key())) {
                throw NoSuchKeyException.builder().message("missing").build();
            }
            return HeadObjectResponse.builder().build();
        });
    }
}
