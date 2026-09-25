package com.harf29.commerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.catalog.sync.CatalogBrandSnapshot;
import com.harf29.commerce.catalog.sync.CatalogProductSnapshot;
import com.harf29.commerce.catalog.sync.CatalogProjectionWriter;
import com.harf29.commerce.catalog.sync.CatalogSkuSnapshot;
import com.harf29.commerce.catalog.sync.CatalogSyncMode;
import com.harf29.commerce.catalog.sync.CatalogSyncRunRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class PublicCatalogApiCacheIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine")
        .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("catalog.cache.enabled", () -> "true");
        registry.add("catalog.cache.ttl-seconds", () -> "600");
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired CatalogProjectionWriter writer;
    @Autowired CatalogSyncRunRepository runs;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    @BeforeEach
    void cleanCatalog() {
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from durable_jobs");
        jdbc.update("delete from catalog_sync_records");
        jdbc.update("delete from catalog_sync_runs");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_product_attribute_values");
        jdbc.update("delete from catalog_attribute_options");
        jdbc.update("delete from catalog_attributes");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("delete from catalog_brands");
    }

    @Test
    void dbToApiPaginationPublicationBoundaryAndB2BLeakageAreControlled() throws Exception {
        long brandId = insertBrand();
        long categoryId = insertCategory("kirtasiye", "Kırtasiye", 1);

        long first = insertProduct("ERP-N07-1", "n07-defter", "N07 Defter", brandId, true, "PUBLISHED", 10);
        linkPrimaryCategory(first, categoryId);
        insertSku(first, "ERP-N07-SKU-1", "N07-SKU-1", "149.90", true);

        long second = insertProduct("ERP-N07-2", "n07-marker", "N07 Marker", brandId, true, "PUBLISHED", 20);
        linkPrimaryCategory(second, categoryId);
        insertSku(second, "ERP-N07-SKU-2", "N07-SKU-2", "249.90", true);

        long draft = insertProduct("ERP-N07-DRAFT", "n07-gizli", "Gizli Ürün", brandId, true, "DRAFT", 30);
        linkPrimaryCategory(draft, categoryId);
        insertSku(draft, "ERP-N07-SKU-D", "N07-SKU-D", "9999.90", true);

        HttpResponse<String> categories = get("/api/v1/catalog/categories");
        assertThat(categories.statusCode()).isEqualTo(200);
        assertThat(categories.body()).contains("\"slug\":\"kirtasiye\"").contains("\"productCount\":2");
        assertNoB2BLeak(categories.body());

        HttpResponse<String> page0 = get("/api/v1/catalog/categories/kirtasiye/products?page=0&size=1");
        HttpResponse<String> page1 = get("/api/v1/catalog/categories/kirtasiye/products?page=1&size=1");
        assertThat(page0.statusCode()).isEqualTo(200);
        assertThat(page1.statusCode()).isEqualTo(200);
        assertThat(page0.body()).contains("\"page\":0", "\"size\":1", "\"totalItems\":2", "\"totalPages\":2");
        assertThat(page1.body()).contains("\"page\":1");
        assertThat(page0.body()).doesNotContain("n07-gizli");
        assertThat(page1.body()).doesNotContain("n07-gizli");
        assertNoB2BLeak(page0.body());

        assertThat(get("/api/v1/catalog/products/n07-gizli").statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/catalog/categories/kirtasiye/products?page=-1&size=24").statusCode()).isEqualTo(400);
        assertThat(get("/api/v1/catalog/categories/kirtasiye/products?page=0&size=61").statusCode()).isEqualTo(400);
    }

    @Test
    void syncProjectionInvalidatesRedisAndNextReadSeesUpdatedPublicProduct() throws Exception {
        long brandId = insertBrand();
        long categoryId = insertCategory("kirtasiye", "Kırtasiye", 1);
        long productId = insertProduct("ERP-CACHE-1", "cache-urun", "Eski Ad", brandId, true, "PUBLISHED", 1);
        linkPrimaryCategory(productId, categoryId);
        insertSku(productId, "ERP-CACHE-SKU-1", "CACHE-SKU-1", "100.00", true);

        HttpResponse<String> cached = get("/api/v1/catalog/products/cache-urun");
        assertThat(cached.statusCode()).isEqualTo(200);
        assertThat(cached.body()).contains("\"name\":\"Eski Ad\"", "\"publicPrice\":100.00");

        long runId = runs.start("n07-test", CatalogSyncMode.DELTA, "W-1");
        writer.apply(runId, new CatalogProductSnapshot(
            "ERP-CACHE-1",
            "Yeni Ad",
            new CatalogBrandSnapshot("ERP-BRAND-N07", "29 Harf N07"),
            true,
            2,
            "v2",
            Instant.parse("2026-09-25T12:00:00Z"),
            List.of(new CatalogSkuSnapshot(
                "ERP-CACHE-SKU-1",
                "CACHE-SKU-1",
                "default",
                "8690000007001",
                "AD",
                "TRY",
                new BigDecimal("20.00"),
                new BigDecimal("125.50"),
                null,
                new BigDecimal("7.000"),
                true,
                2,
                "v2",
                Instant.parse("2026-09-25T12:00:00Z")
            ))
        ));

        HttpResponse<String> refreshed = get("/api/v1/catalog/products/cache-urun");
        assertThat(refreshed.statusCode()).isEqualTo(200);
        assertThat(refreshed.body()).contains("\"name\":\"Yeni Ad\"", "\"publicPrice\":125.50");
        assertNoB2BLeak(refreshed.body());
    }

    private void assertNoB2BLeak(String body) {
        assertThat(body.toLowerCase())
            .doesNotContain("fiyat1")
            .doesNotContain("b2b_price")
            .doesNotContain("cost_price")
            .doesNotContain("purchase_price");
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(
            HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString()
        );
    }

    private long insertBrand() {
        return jdbc.queryForObject(
            "insert into catalog_brands(slug, name, erp_external_id) values ('n07-brand', '29 Harf N07', 'ERP-BRAND-N07') returning id",
            Long.class
        );
    }

    private long insertCategory(String slug, String name, int sortOrder) {
        return jdbc.queryForObject(
            "insert into catalog_categories(slug, name, sort_order, is_active) values (?, ?, ?, true) returning id",
            Long.class,
            slug,
            name,
            sortOrder
        );
    }

    private long insertProduct(
        String erpId,
        String slug,
        String name,
        long brandId,
        boolean active,
        String status,
        long revision
    ) {
        return jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description, is_active,
                publication_status, published_at, source_revision, external_version
            )
            values (?, ?, ?, ?, 'N07 API entegrasyon ürünü', ?, ?,
                    case when ? = 'PUBLISHED' then now() - interval '1 minute' else null end,
                    ?, ?)
            returning id
            """,
            Long.class,
            erpId,
            slug,
            brandId,
            name,
            active,
            status,
            status,
            revision,
            "v" + revision
        );
    }

    private void linkPrimaryCategory(long productId, long categoryId) {
        jdbc.update(
            "insert into catalog_product_categories(product_id, category_id, sort_order, is_primary) values (?, ?, 0, true)",
            productId,
            categoryId
        );
    }

    private void insertSku(long productId, String erpSkuId, String skuCode, String price, boolean active) {
        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active, source_revision
            )
            values (?, ?, ?, 'default', '8690000007001', 'AD', 'TRY', 20.00, ?, 10.000, ?, 1)
            """,
            productId,
            erpSkuId,
            skuCode,
            new BigDecimal(price),
            active
        );
    }
}
