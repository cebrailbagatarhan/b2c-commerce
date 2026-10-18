package com.harf29.commerce.salesfeed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.ByteArrayInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "feed.google-merchant-enabled=true",
    "feed.public-base-url=https://magaza.example/ignored/path",
    "feed.google-merchant-token=s3cret-token",
})
@AutoConfigureMockMvc
class GoogleMerchantFeedIntegrationTests {
    static final String PATH = "/api/v1/catalog/feeds/google-merchant.xml";

    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired GoogleMerchantFeedService service;

    @BeforeEach
    void clean() {
        service.invalidate();
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("delete from catalog_attribute_options");
        jdbc.update("delete from catalog_attributes");
        jdbc.update("delete from catalog_brands");
    }

    @Test
    void tokenIsRequiredWhenConfigured() throws Exception {
        assertThat(mvc.perform(get(PATH)).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(PATH).param("token", "wrong")).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(get(PATH).param("token", "s3cret-token")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void feedContainsOnlyPublishedPricedVariantsGroupedByProduct() throws Exception {
        long brand = brand("Marka A");
        long cat = category("fd-mutfak", "Mutfak");
        long attr = attribute("renk");
        long red = option(attr, "kirmizi", "Kırmızı");
        long blue = option(attr, "mavi", "Mavi");

        long published = product("fd-bardak", "PUBLISHED", true, "-1 minute", cat, brand, "Su bardağı & kupa");
        long skuRed = sku(published, "FD-1", "100.00", true, "4006381333931", "7.000");
        long skuBlue = sku(published, "FD-2", "120.50", true, "internal-12", "0.000");
        jdbc.update("insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?, ?, ?)", skuRed, attr, red);
        jdbc.update("insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?, ?, ?)", skuBlue, attr, blue);
        image(published, null, "fd-k1", "https://cdn.example/bardak.jpg", 0);
        image(null, skuBlue, "fd-k2", "https://cdn.example/bardak-mavi.jpg", 0);
        sku(published, "FD-INACTIVE", "99.00", false, null, "1.000");

        long draft = product("fd-taslak", "DRAFT", true, null, cat, brand, "x");
        sku(draft, "FD-3", "20.00", true, null, "5.000");
        long future = product("fd-gelecek", "PUBLISHED", true, "+1 day", cat, brand, "x");
        sku(future, "FD-4", "20.00", true, null, "5.000");
        long inactive = product("fd-pasif", "PUBLISHED", false, "-1 minute", cat, brand, "x");
        sku(inactive, "FD-5", "20.00", true, null, "5.000");
        long noImage = product("fd-resimsiz", "PUBLISHED", true, "-1 minute", cat, brand, "x");
        sku(noImage, "FD-6", "20.00", true, null, "5.000");
        long noPrice = product("fd-fiyatsiz", "PUBLISHED", true, "-1 minute", cat, brand, "x");
        sku(noPrice, "FD-7", null, true, null, "5.000");
        image(noPrice, null, "fd-k3", "https://cdn.example/x.jpg", 0);

        MockHttpServletResponse response = mvc.perform(get(PATH).param("token", "s3cret-token")).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).contains("xml");
        assertThat(response.getHeader("ETag")).isNotBlank();
        assertThat(response.getHeader("X-Robots-Tag")).contains("noindex");
        assertThat(response.getHeader("Cache-Control")).contains("private");
        String xml = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        // well formed
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(doc.getElementsByTagName("item").getLength()).isEqualTo(2);

        assertThat(xml).contains("<g:id>FD-1</g:id>", "<g:id>FD-2</g:id>");
        assertThat(xml).doesNotContain("FD-3", "FD-4", "FD-5", "FD-6", "FD-7", "FD-INACTIVE");
        assertThat(xml).contains("<g:item_group_id>fd-bardak</g:item_group_id>");
        assertThat(xml).contains("<g:price>100.00 TRY</g:price>", "<g:price>120.50 TRY</g:price>");
        assertThat(xml).contains("<g:availability>in_stock</g:availability>", "<g:availability>out_of_stock</g:availability>");
        assertThat(xml).contains("<g:gtin>4006381333931</g:gtin>");
        assertThat(xml).doesNotContain("internal-12");
        assertThat(xml).contains("<g:color>Kırmızı</g:color>", "<g:color>Mavi</g:color>");
        assertThat(xml).contains("<g:image_link>https://cdn.example/bardak.jpg</g:image_link>",
            "<g:image_link>https://cdn.example/bardak-mavi.jpg</g:image_link>");
        assertThat(xml).contains("<link>https://magaza.example/urun/fd-bardak</link>");
        assertThat(xml).contains("<g:product_type>Mutfak</g:product_type>");
        assertThat(xml).contains("<g:brand>Marka A</g:brand>");
        assertThat(xml.toLowerCase()).doesNotContain("fiyat1").doesNotContain("cost_price").doesNotContain("erp-");

        var status = service.status();
        assertThat(status.active()).isTrue();
        assertThat(status.tokenRequired()).isTrue();
        assertThat(status.itemCount()).isEqualTo(2);
        assertThat(status.excluded()).containsEntry("MISSING_IMAGE", 1).containsEntry("MISSING_PRICE", 1);
        assertThat(status.warnings()).containsEntry("INVALID_GTIN", 1);
        assertThat(status.toString()).doesNotContain("s3cret-token");
    }

    @Test
    void conditionalGetReturnsNotModifiedAndFeedIsCached() throws Exception {
        long brand = brand("Marka B");
        long cat = category("fd-c2", "Kat");
        long p = product("fd-onbellek", "PUBLISHED", true, "-1 minute", cat, brand, "d");
        sku(p, "FD-C1", "10.00", true, null, "5.000");
        image(p, null, "fd-k9", "https://cdn.example/c.jpg", 0);

        MockHttpServletResponse first = mvc.perform(get(PATH).param("token", "s3cret-token")).andReturn().getResponse();
        String etag = first.getHeader("ETag");
        // A catalog change inside the cache window must not reach the feed (no per-request DB work).
        jdbc.update("update catalog_skus set public_price = 55.00 where sku_code = 'FD-C1'");
        MockHttpServletResponse second = mvc.perform(get(PATH).param("token", "s3cret-token").header("If-None-Match", etag))
            .andReturn().getResponse();
        assertThat(second.getStatus()).isEqualTo(304);
        assertThat(mvc.perform(get(PATH).param("token", "s3cret-token")).andReturn().getResponse().getContentAsString())
            .contains("10.00 TRY").doesNotContain("55.00 TRY");
        service.invalidate();
        assertThat(mvc.perform(get(PATH).param("token", "s3cret-token")).andReturn().getResponse().getContentAsString())
            .contains("55.00 TRY");
    }

    private long brand(String name) {
        return jdbc.queryForObject("insert into catalog_brands(slug, name) values (?, ?) returning id", Long.class,
            name.toLowerCase().replace(' ', '-'), name);
    }

    private long category(String slug, String name) {
        return jdbc.queryForObject(
            "insert into catalog_categories(slug, name, sort_order, is_active) values (?, ?, 1, true) returning id",
            Long.class, slug, name);
    }

    private long attribute(String code) {
        return jdbc.queryForObject("insert into catalog_attributes(code, name) values (?, ?) returning id", Long.class, code, code);
    }

    private long option(long attributeId, String code, String label) {
        return jdbc.queryForObject("insert into catalog_attribute_options(attribute_id, code, label) values (?, ?, ?) returning id",
            Long.class, attributeId, code, label);
    }

    private long product(String slug, String status, boolean active, String publishedOffset, long categoryId, long brandId, String name) {
        long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, brand_id, is_active,
                publication_status, published_at, source_revision, external_version)
            values (?, ?, ?, '<p>Açıklama</p>', ?, ?, ?,
                    case when ?::text is null then null else now() + (?::text)::interval end, 1, 'v1')
            returning id
            """, Long.class, "ERP-" + slug, slug, name.equals("x") || name.equals("d") ? slug : name, brandId, active, status,
            publishedOffset, publishedOffset);
        jdbc.update(
            "insert into catalog_product_categories(product_id, category_id, sort_order, is_primary) values (?, ?, 0, true)",
            id, categoryId);
        return id;
    }

    private long sku(long productId, String code, String price, boolean active, String barcode, String stock) {
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency,
                vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, ?, ?, 'AD', 'TRY', 20.00, ?::numeric, ?::numeric, ?, 1)
            returning id
            """, Long.class, productId, "E-" + code, code, code, barcode, price, stock, active);
    }

    private void image(Long productId, Long skuId, String key, String url, int order) {
        jdbc.update("""
            insert into catalog_product_images(product_id, sku_id, storage_key, cdn_url, media_type, byte_size, width, height, sort_order)
            values (?, ?, ?, ?, 'image/jpeg', 1000, 800, 800, ?)
            """, productId, skuId, key, url, order);
    }
}
