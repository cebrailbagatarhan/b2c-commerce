package com.harf29.commerce.catalog.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

class CatalogImageStorageTests {
    @Test
    void validatorRejectsOversizeUnsupportedAndInvalidDimensions() {
        CatalogImageValidator validator = new CatalogImageValidator(1024);

        assertThatThrownBy(() -> validator.validate(upload("image/svg+xml", 100, 10, 10)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Unsupported image type");
        assertThatThrownBy(() -> validator.validate(upload("image/webp", 1025, 10, 10)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("byte size");
        assertThatThrownBy(() -> validator.validate(upload("image/png", 100, 0, 10)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("dimensions");
    }

    @Test
    void cdnPolicyRequiresHttpsAndRejectsTraversal() {
        assertThatThrownBy(() -> new CdnUrlPolicy("http://cdn.example.com"))
            .isInstanceOf(IllegalArgumentException.class);

        CdnUrlPolicy policy = new CdnUrlPolicy("https://cdn.example.com/assets");
        assertThat(policy.publicUrl("catalog/42/a.webp").toString())
            .isEqualTo("https://cdn.example.com/assets/catalog/42/a.webp");
        assertThatThrownBy(() -> policy.publicUrl("../secret"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void s3AdapterValidatesUploadsAndReturnsOnlyCdnUrl() {
        S3Client s3 = mock(S3Client.class);
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
            .thenReturn(PutObjectResponse.builder().build());

        S3CatalogImageStorage storage = new S3CatalogImageStorage(
            s3,
            "catalog-test",
            new CatalogImageValidator(2048),
            new CdnUrlPolicy("https://cdn.example.com")
        );

        var stored = storage.store(42L, upload("image/webp", 4, 20, 20));

        assertThat(stored.storageKey()).startsWith("catalog/42/").endsWith(".webp");
        assertThat(stored.publicUrl().toString()).startsWith("https://cdn.example.com/catalog/42/");
        verify(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
    }

    private CatalogImageUpload upload(String contentType, long bytes, int width, int height) {
        byte[] payload = new byte[(int) Math.min(bytes, 4)];
        return new CatalogImageUpload(contentType, bytes, width, height, new ByteArrayInputStream(payload));
    }
}
