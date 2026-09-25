package com.harf29.commerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class CatalogSchemaIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired JdbcTemplate jdbc;
    @Autowired PublicCatalogRepository catalog;
    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    @BeforeEach
    void cleanCatalog() {
        jdbc.update("delete from search_index_outbox");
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
    void flywayV2BuildsCatalogSchemaAndUniqueErpAndSlugConstraints() {
        Integer migration = jdbc.queryForObject(
            "select count(*) from flyway_schema_history where version = '2' and success = true", Integer.class);
        assertThat(migration).isEqualTo(1);

        long brandId = insertBrand();
        insertProduct("ERP-P-1", "benzersiz-urun", brandId, true, "PUBLISHED");

        assertThatThrownBy(() ->
            insertProduct("ERP-P-1", "baska-slug", brandId, true, "PUBLISHED"))
            .isInstanceOf(DataAccessException.class);

        assertThatThrownBy(() ->
            insertProduct("ERP-P-2", "benzersiz-urun", brandId, true, "PUBLISHED"))
            .isInstanceOf(DataAccessException.class);
    }

    @Test
    void publicApiHidesDraftInactiveAndFutureProducts() throws Exception {
        long brandId = insertBrand();
        long visibleId = insertProduct("ERP-VISIBLE", "gorunur-urun", brandId, true, "PUBLISHED");
        insertSku(visibleId, "ERP-SKU-V", "SKU-V", "default", true);
        insertProduct("ERP-DRAFT", "taslak-urun", brandId, true, "DRAFT");
        long inactiveId = insertProduct("ERP-INACTIVE", "pasif-urun", brandId, false, "PUBLISHED");
        insertSku(inactiveId, "ERP-SKU-I", "SKU-I", "default", true);
        long futureId = insertProduct("ERP-FUTURE", "gelecek-urun", brandId, true, "PUBLISHED");
        jdbc.update("update catalog_products set published_at = now() + interval '1 day' where id = ?", futureId);
        insertSku(futureId, "ERP-SKU-F", "SKU-F", "default", true);

        assertThat(get("/api/v1/catalog/products/gorunur-urun").statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/catalog/products/gorunur-urun").body()).contains("\"slug\":\"gorunur-urun\"");
        assertThat(get("/api/v1/catalog/products/taslak-urun").statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/catalog/products/pasif-urun").statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/catalog/products/gelecek-urun").statusCode()).isEqualTo(404);
    }

    @Test
    void imageOrderAndVariantOptionsArePreserved() {
        long brandId = insertBrand();
        long productId = insertProduct("ERP-VARIANT", "varyantli-urun", brandId, true, "PUBLISHED");
        long blackSku = insertSku(productId, "ERP-SKU-B", "SKU-B", "color-black", true);
        long whiteSku = insertSku(productId, "ERP-SKU-W", "SKU-W", "color-white", true);

        Long attributeId = jdbc.queryForObject(
            "insert into catalog_attributes(code, name, sort_order) values ('color', 'Renk', 1) returning id",
            Long.class);
        Long blackOption = jdbc.queryForObject(
            "insert into catalog_attribute_options(attribute_id, code, label, sort_order) values (?, 'black', 'Siyah', 1) returning id",
            Long.class, attributeId);
        Long whiteOption = jdbc.queryForObject(
            "insert into catalog_attribute_options(attribute_id, code, label, sort_order) values (?, 'white', 'Beyaz', 2) returning id",
            Long.class, attributeId);
        jdbc.update("insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?, ?, ?)",
            blackSku, attributeId, blackOption);
        jdbc.update("insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?, ?, ?)",
            whiteSku, attributeId, whiteOption);

        jdbc.update("""
            insert into catalog_product_images(product_id, storage_key, cdn_url, media_type, byte_size, width, height, alt_text, sort_order)
            values (?, 'catalog/p/second.webp', 'https://cdn.example.com/catalog/p/second.webp', 'image/webp', 1200, 800, 800, 'İkinci', 1)
            """, productId);
        jdbc.update("""
            insert into catalog_product_images(product_id, storage_key, cdn_url, media_type, byte_size, width, height, alt_text, sort_order)
            values (?, 'catalog/p/first.webp', 'https://cdn.example.com/catalog/p/first.webp', 'image/webp', 1100, 800, 800, 'Birinci', 0)
            """, productId);

        PublicCatalogProduct product = catalog.findBySlug("varyantli-urun").orElseThrow();

        assertThat(product.images()).extracting(PublicCatalogProduct.PublicCatalogImage::sortOrder)
            .containsExactly(0, 1);
        assertThat(product.variants()).extracting(PublicCatalogProduct.PublicCatalogVariant::variantKey)
            .containsExactly("color-black", "color-white");
        assertThat(product.variants().get(0).options())
            .extracting(PublicCatalogProduct.PublicCatalogOption::label)
            .containsExactly("Siyah");

        assertThatThrownBy(() -> jdbc.update("""
            insert into catalog_product_images(product_id, storage_key, cdn_url, media_type, byte_size, width, height, sort_order)
            values (?, 'catalog/p/duplicate.webp', 'https://cdn.example.com/catalog/p/duplicate.webp', 'image/webp', 100, 20, 20, 0)
            """, productId)).isInstanceOf(DataAccessException.class);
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
            "insert into catalog_brands(slug, name, erp_external_id) values ('demo-brand', 'Demo Brand', 'ERP-BRAND-1') returning id",
            Long.class);
    }

    private long insertProduct(String erpId, String slug, long brandId, boolean active, String status) {
        return jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, brand_id, name, description, is_active, publication_status, published_at)
            values (?, ?, ?, ?, 'N04 test ürünü', ?, ?, case when ? = 'PUBLISHED' then now() - interval '1 minute' else null end)
            returning id
            """,
            Long.class,
            erpId, slug, brandId, "Ürün " + erpId, active, status, status);
    }

    private long insertSku(long productId, String erpSkuId, String skuCode, String variantKey, boolean active) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, public_price, stock_quantity, is_active)
            values (?, ?, ?, ?, ?, 149.90, 10.000, ?)
            returning id
            """,
            Long.class,
            productId, erpSkuId, skuCode, variantKey, "B-" + skuCode, active);
    }
}
