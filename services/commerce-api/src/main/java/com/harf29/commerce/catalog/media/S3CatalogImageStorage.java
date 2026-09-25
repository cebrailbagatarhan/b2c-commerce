package com.harf29.commerce.catalog.media;

import java.util.Map;
import java.util.UUID;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

public final class S3CatalogImageStorage implements CatalogImageStorage {
    private static final Map<String, String> EXTENSIONS = Map.of(
        "image/jpeg", "jpg",
        "image/png", "png",
        "image/webp", "webp"
    );

    private final S3Client s3;
    private final String bucket;
    private final CatalogImageValidator validator;
    private final CdnUrlPolicy cdnUrlPolicy;

    public S3CatalogImageStorage(
        S3Client s3,
        String bucket,
        CatalogImageValidator validator,
        CdnUrlPolicy cdnUrlPolicy
    ) {
        this.s3 = s3;
        this.bucket = requireText(bucket, "bucket");
        this.validator = validator;
        this.cdnUrlPolicy = cdnUrlPolicy;
    }

    @Override
    public StoredCatalogImage store(long ownerId, CatalogImageUpload upload) {
        if (ownerId <= 0) {
            throw new IllegalArgumentException("ownerId must be positive.");
        }
        validator.validate(upload);

        String extension = EXTENSIONS.get(upload.contentType());
        String storageKey = "catalog/" + ownerId + "/" + UUID.randomUUID() + "." + extension;

        PutObjectRequest request = PutObjectRequest.builder()
            .bucket(bucket)
            .key(storageKey)
            .contentType(upload.contentType())
            .contentLength(upload.byteSize())
            .metadata(Map.of(
                "width", Integer.toString(upload.width()),
                "height", Integer.toString(upload.height())
            ))
            .build();

        s3.putObject(request, RequestBody.fromInputStream(upload.content(), upload.byteSize()));
        return new StoredCatalogImage(storageKey, cdnUrlPolicy.publicUrl(storageKey));
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required.");
        }
        return value;
    }
}
