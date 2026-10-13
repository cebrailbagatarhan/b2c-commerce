package com.harf29.commerce.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PublicCatalogSitemapIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @BeforeEach
    void clean() {
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
    }

    @Test
    void sitemapListsOnlyPublishedPricedProductsAndCategoriesWithoutPrivateFields() throws Exception {
        long visibleCategory = category("sm-gorunur");
        long emptyCategory = category("sm-yalniz-taslak");

        long published = product("sm-yayinda", "PUBLISHED", true, "-1 minute", visibleCategory);
        sku(published, "SM-1", "10.00", true);
        long draft = product("sm-taslak", "DRAFT", true, null, emptyCategory);
        sku(draft, "SM-2", "20.00", true);
        long inactive = product("sm-pasif", "PUBLISHED", false, "-1 minute", visibleCategory);
        sku(inactive, "SM-3", "30.00", true);
        long future = product("sm-gelecek", "PUBLISHED", true, "+1 day", visibleCategory);
        sku(future, "SM-4", "40.00", true);
        long unpriced = product("sm-fiyatsiz", "PUBLISHED", true, "-1 minute", visibleCategory);
        sku(unpriced, "SM-5", null, true);

        var result = mvc.perform(get("/api/v1/catalog/sitemap")).andReturn().getResponse();
        assertThat(result.getStatus()).isEqualTo(200);
        assertThat(result.getHeader("Cache-Control")).contains("max-age=300").contains("public");
        String body = result.getContentAsString();
        assertThat(body).contains("\"slug\":\"sm-yayinda\"").contains("\"slug\":\"sm-gorunur\"").contains("updatedAt");
        assertThat(body)
            .doesNotContain("sm-taslak", "sm-pasif", "sm-gelecek", "sm-fiyatsiz", "sm-yalniz-taslak")
            .doesNotContain("publicPrice", "stockQuantity", "barcode");
        assertThat(body.toLowerCase()).doesNotContain("fiyat1").doesNotContain("cost_price");
    }

    @Test
    void sitemapIncludesActiveAncestorsOfCategoriesWithPublishedProducts() throws Exception {
        long root = category("sm-kok");
        long middle = category("sm-orta");
        long inactiveMiddle = category("sm-pasif-orta");
        long leaf = category("sm-yaprak");
        long viaInactive = category("sm-pasif-alt");
        category("sm-bos-kok");
        jdbc.update("update catalog_categories set parent_id = ? where id = ?", root, middle);
        jdbc.update("update catalog_categories set parent_id = ? where id = ?", middle, leaf);
        jdbc.update("update catalog_categories set parent_id = ?, is_active = false where id = ?", root, inactiveMiddle);
        jdbc.update("update catalog_categories set parent_id = ? where id = ?", inactiveMiddle, viaInactive);
        long p1 = product("sm-yaprak-urun", "PUBLISHED", true, "-1 minute", leaf);
        sku(p1, "SM-A1", "10.00", true);
        long p2 = product("sm-pasif-alt-urun", "PUBLISHED", true, "-1 minute", viaInactive);
        sku(p2, "SM-A2", "10.00", true);

        String body = mvc.perform(get("/api/v1/catalog/sitemap")).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("\"slug\":\"sm-yaprak\"", "\"slug\":\"sm-orta\"", "\"slug\":\"sm-kok\"");
        assertThat(body).doesNotContain("sm-pasif-orta", "sm-bos-kok");
    }

    private long category(String slug) {
        return jdbc.queryForObject(
            "insert into catalog_categories(slug, name, sort_order, is_active) values (?, ?, 1, true) returning id",
            Long.class, slug, slug);
    }

    private long product(String slug, String status, boolean active, String publishedOffset, long categoryId) {
        long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active,
                publication_status, published_at, source_revision, external_version)
            values (?, ?, ?, 'sitemap test', ?, ?,
                    case when ?::text is null then null else now() + (?::text)::interval end, 1, 'v1')
            returning id
            """, Long.class, "ERP-" + slug, slug, slug, active, status, publishedOffset, publishedOffset);
        jdbc.update(
            "insert into catalog_product_categories(product_id, category_id, sort_order, is_primary) values (?, ?, 0, true)",
            id, categoryId);
        return id;
    }

    private void sku(long productId, String code, String price, boolean active) {
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, 'default', '8690000000001', 'AD', 'TRY', 20.00, ?::numeric, 5.000, ?, 1)
            """, productId, "E-" + code, code, price, active);
    }
}
