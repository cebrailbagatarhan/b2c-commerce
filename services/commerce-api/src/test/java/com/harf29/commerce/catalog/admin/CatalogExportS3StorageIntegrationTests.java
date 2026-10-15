package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.storage.InMemoryS3;
import com.harf29.commerce.storage.S3PrivateDocumentStore;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/**
 * 7. tur: the whole background-export suite again with {@code private-documents.backend=s3}: export files go to the
 * private bucket, are downloaded through the audited API, and are deleted from the bucket when they expire.
 */
class CatalogExportS3StorageIntegrationTests extends CatalogExportJobIntegrationTests {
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
    void exportFileLivesInTheBucketIsServedThroughTheApiAndDeletedOnExpiry() throws Exception {
        long product = product("s3-dosya", "S3 dosya");
        skus(product, 30, "S3X");
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        String id = send(post("/api/v1/admin/catalog/skus/export-jobs"), admin, Map.of("format", "csv"), 202).path("id").asString();
        assertThat(worker.runOnce()).isEqualTo(1);

        var row = jdbc.queryForMap("select content, storage_backend, storage_key from catalog_export_files");
        assertThat(row.get("content")).isNull();
        assertThat(row.get("storage_backend")).isEqualTo("s3");
        assertThat(S3.objects).containsOnlyKeys("private-test/private/" + row.get("storage_key"));
        assertThat(S3.puts.getFirst().serverSideEncryption()).isEqualTo(ServerSideEncryption.AES256);
        String body = mvc.perform(get("/api/v1/admin/catalog/skus/export-jobs/" + id + "/download").cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).contains("S3X");
        assertThat(count("select count(*) from staff_audit_events where action = 'CATALOG_SKU_EXPORT'")).isEqualTo(1);

        jdbc.update("update catalog_export_jobs set expires_at = now() - interval '1 minute'");
        worker.runOnce();
        assertThat(S3.objects).isEmpty();
        assertThat(count("select count(*) from catalog_export_files")).isZero();
    }
}
