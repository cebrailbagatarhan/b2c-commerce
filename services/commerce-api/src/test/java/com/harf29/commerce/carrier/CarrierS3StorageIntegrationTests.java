package com.harf29.commerce.carrier;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.storage.InMemoryS3;
import com.harf29.commerce.storage.S3PrivateDocumentStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * 7. tur: the whole carrier suite again with {@code private-documents.backend=s3} (in-process S3 double): labels
 * are written to the private bucket, served through the existing staff-only download and removed on cancel.
 */
class CarrierS3StorageIntegrationTests extends CarrierIntegrationTests {
    static final InMemoryS3 S3 = new InMemoryS3();

    @TestConfiguration
    static class S3Config {
        @Bean
        S3PrivateDocumentStore s3PrivateDocumentStore() {
            return new S3PrivateDocumentStore(S3.client, "private-test", "private/", ServerSideEncryption.AES256, null);
        }
    }

    @DynamicPropertySource
    static void s3(DynamicPropertyRegistry registry) {
        registry.add("private-documents.backend", () -> "s3");
    }

    @BeforeEach
    void clearBucket() {
        S3.objects.clear();
        S3.puts.clear();
    }

    @Test
    void labelIsStoredEncryptedInTheBucketNotInTheRowAndDownloadsStreamFromIt() {
        createdShipment("s3-label");

        var row = jdbc.queryForMap("select label_content, label_storage_backend, label_storage_key, label_sha256 from carrier_shipments");
        assertThat(row.get("label_content")).isNull();
        assertThat(row.get("label_storage_backend")).isEqualTo("s3");
        assertThat((String) row.get("label_storage_key")).startsWith("carrier-label/");
        assertThat(S3.objects).containsOnlyKeys("private-test/private/" + row.get("label_storage_key"));
        assertThat(S3.puts.getFirst().serverSideEncryption()).isEqualTo(ServerSideEncryption.AES256);
        assertThat(S3.puts.getFirst().acl()).isNull();

        var label = carrier.label(adminId, "s3-label", "pkg-1");
        assertThat(label.content()).startsWith("%PDF".getBytes());
        assertThat(com.harf29.commerce.carrier.CarrierTrackingService.sha256(label.content())).isEqualTo(row.get("label_sha256"));
        assertThat(carrier.view("s3-label").items().getFirst().labelAvailable()).isTrue();
    }
}
