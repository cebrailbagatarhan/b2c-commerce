package com.harf29.commerce.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

class PrivateDocumentStoreTests {
    private static final byte[] PDF = "%PDF-1.7 test".getBytes(StandardCharsets.ISO_8859_1);

    private S3PrivateDocumentStore store(InMemoryS3 s3, ServerSideEncryption sse) {
        return new S3PrivateDocumentStore(s3.client, "private-bucket", "/private", sse, null);
    }

    @Test
    void s3PutGetExistsDeleteRoundTripWithPrefixAndEncryptionHeader() {
        InMemoryS3 s3 = new InMemoryS3();
        S3PrivateDocumentStore store = store(s3, ServerSideEncryption.AES256);
        String key = PrivateDocumentKeys.invoice(42, "PDF");

        assertThat(store.exists(key)).isFalse();
        assertThat(store.get(key)).isEmpty();
        store.put(key, "application/pdf", PDF);

        assertThat(s3.objects).containsOnlyKeys("private-bucket/private/invoice/42/PDF");
        assertThat(store.exists(key)).isTrue();
        assertThat(store.get(key)).contains(PDF);
        var request = s3.puts.getFirst();
        assertThat(request.serverSideEncryption()).isEqualTo(ServerSideEncryption.AES256);
        assertThat(request.acl()).isNull(); // no public ACL, ever
        assertThat(request.contentType()).isEqualTo("application/pdf");
        assertThat(request.contentLength()).isEqualTo(PDF.length);
        assertThat(request.cacheControl()).contains("no-store");

        store.delete(key);
        store.delete(key); // idempotent
        assertThat(store.exists(key)).isFalse();
    }

    @Test
    void s3WithoutEncryptionOnlyWhenExplicitlyDisabledAndKmsKeyIsForwarded() {
        InMemoryS3 s3 = new InMemoryS3();
        store(s3, null).put(PrivateDocumentKeys.catalogExport(7), "text/csv", PDF);
        assertThat(s3.puts.getFirst().serverSideEncryption()).isNull();

        InMemoryS3 kms = new InMemoryS3();
        new S3PrivateDocumentStore(kms.client, "b", "", ServerSideEncryption.AWS_KMS, "key-1")
            .put(PrivateDocumentKeys.carrierLabel(3), "application/pdf", PDF);
        assertThat(kms.puts.getFirst().serverSideEncryption()).isEqualTo(ServerSideEncryption.AWS_KMS);
        assertThat(kms.puts.getFirst().ssekmsKeyId()).isEqualTo("key-1");
        assertThat(kms.objects).containsOnlyKeys("b/carrier-label/3");
    }

    @Test
    void keysAreOpaqueDeterministicAndRejectTraversalAndFreeText() {
        assertThat(PrivateDocumentKeys.invoice(1, "XML")).isEqualTo("invoice/1/XML");
        assertThat(PrivateDocumentKeys.carrierLabel(9)).isEqualTo("carrier-label/9");
        assertThat(PrivateDocumentKeys.catalogExport(5)).isEqualTo("catalog-export/5");
        for (String bad : new String[] {"../secret", "invoice/1/pdf", "invoice/abc/PDF", "orders/ORD-1/a.pdf", "", "invoice/1/PDF/../x"}) {
            assertThatThrownBy(() -> PrivateDocumentKeys.validate(bad)).isInstanceOf(IllegalArgumentException.class);
        }
        InMemoryS3 s3 = new InMemoryS3();
        assertThatThrownBy(() -> store(s3, ServerSideEncryption.AES256).put("../x", "a/b", PDF))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(s3.objects).isEmpty();
    }

    @Test
    void registryDefaultsToDatabaseAndResolvesBackendsPerRow() {
        PrivateDocumentStore db = new DatabasePrivateDocumentStore(null);
        PrivateDocumentStores onlyDb = new PrivateDocumentStores(db, null, null);
        assertThat(onlyDb.active()).isSameAs(db);
        assertThat(onlyDb.activeIsInline()).isTrue();
        assertThat(onlyDb.s3IfConfigured()).isEmpty();
        // rows written to s3 earlier stay unreadable-with-a-clear-error rather than silently empty
        assertThatThrownBy(() -> onlyDb.forBackend("s3")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> onlyDb.forBackend("ftp")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PrivateDocumentStores(db, null, "s3")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new PrivateDocumentStores(db, null, "gcs")).isInstanceOf(IllegalStateException.class);

        PrivateDocumentStore s3 = store(new InMemoryS3(), ServerSideEncryption.AES256);
        PrivateDocumentStores both = new PrivateDocumentStores(db, s3, "s3");
        assertThat(both.active()).isSameAs(s3);
        assertThat(both.activeIsInline()).isFalse();
        assertThat(both.forBackend("database")).isSameAs(db); // roll-back path keeps old rows readable
    }

    @Test
    void sseSettingIsParsedStrictly() {
        assertThat(PrivateDocumentConfiguration.sse("AES256")).isEqualTo(ServerSideEncryption.AES256);
        assertThat(PrivateDocumentConfiguration.sse("")).isEqualTo(ServerSideEncryption.AES256);
        assertThat(PrivateDocumentConfiguration.sse("aws:kms")).isEqualTo(ServerSideEncryption.AWS_KMS);
        assertThat(PrivateDocumentConfiguration.sse("none")).isNull();
        assertThatThrownBy(() -> PrivateDocumentConfiguration.sse("plaintext")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void s3ListingPagesThroughOwnKeysOnlyAndStripsThePrefix() {
        InMemoryS3 s3 = new InMemoryS3();
        S3PrivateDocumentStore store = store(s3, ServerSideEncryption.AES256);
        for (int i = 1; i <= 5; i++) store.put(PrivateDocumentKeys.invoice(i, "PDF"), "application/pdf", PDF);
        store.put(PrivateDocumentKeys.carrierLabel(1), "application/pdf", PDF);
        s3.objects.put("private-bucket/private/readme.txt", new byte[] {1}); // foreign object under our prefix
        s3.objects.put("private-bucket/other/invoice/9/PDF", new byte[] {1}); // outside our prefix

        java.util.List<String> seen = new java.util.ArrayList<>();
        String token = null;
        int pages = 0;
        do {
            var page = store.list(token, 3);
            page.objects().forEach(o -> {
                seen.add(o.key());
                assertThat(o.lastModified()).isNotNull();
            });
            token = page.nextToken();
            pages++;
        } while (token != null);

        assertThat(pages).isEqualTo(3); // 7 objects under the prefix, 3 per page
        assertThat(seen).containsExactlyInAnyOrder("invoice/1/PDF", "invoice/2/PDF", "invoice/3/PDF", "invoice/4/PDF",
            "invoice/5/PDF", "carrier-label/1");
    }
}
