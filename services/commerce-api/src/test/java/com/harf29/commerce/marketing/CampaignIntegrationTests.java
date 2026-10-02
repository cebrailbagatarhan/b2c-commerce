package com.harf29.commerce.marketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CampaignIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;

    @BeforeEach
    void clean() {
        jdbc.update("delete from marketing_campaigns");
        jdbc.update("delete from pricing_coupon_redemptions");
        jdbc.update("delete from pricing_coupons");
        jdbc.update("delete from catalog_product_attribute_values");
        jdbc.update("delete from catalog_attributes");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
    }

    @Test
    void publicCampaignsRespectActiveWindowAndTargetContext() throws Exception {
        insertCampaign("all-live", "ALL", null, "ACTIVE", "ALL10");
        insertCampaign("cat-live", "CATEGORY", "kirtasiye", "ACTIVE", "CAT10");
        insertCampaign("product-live", "PRODUCT", "defter", "ACTIVE", "PRD10");
        insertCampaign("paused", "ALL", null, "PAUSED", "PAUSE10");

        JsonNode home = response("/api/v1/marketing/campaigns/active");
        assertThat(home.size()).isEqualTo(1);
        assertThat(home.get(0).path("slug").asText()).isEqualTo("all-live");

        JsonNode category = response("/api/v1/marketing/campaigns/active?category=kirtasiye");
        assertThat(slugs(category)).containsExactly("cat-live", "all-live");

        JsonNode product = response("/api/v1/marketing/campaigns/active?category=kirtasiye&product=defter");
        assertThat(slugs(product)).containsExactly("product-live", "cat-live", "all-live");
    }

    @Test
    void collectionsRespectWindowsPauseLimitsAndHideUpcomingCoupon() throws Exception {
        insertCampaign("current", "ALL", null, "ACTIVE", "NOW10");
        insertCampaign("future", "ALL", null, "ACTIVE", "FUTURE10");
        insertCampaign("far-future", "ALL", null, "ACTIVE", "FAR10");
        insertCampaign("expired", "ALL", null, "ACTIVE", "EXPIRED10");
        insertCampaign("paused", "ALL", null, "PAUSED", "PAUSED10");
        insertCampaign("exhausted", "ALL", null, "ACTIVE", "USED10");
        insertCampaign("draft", "ALL", null, "DRAFT", "DRAFT10");
        jdbc.update("update marketing_campaigns set starts_at=now()+interval '2 days', ends_at=now()+interval '4 days' where slug='future'");
        jdbc.update("update pricing_coupons set starts_at=now()+interval '2 days', ends_at=now()+interval '4 days' where code='FUTURE10'");
        jdbc.update("update marketing_campaigns set starts_at=now()+interval '8 days', ends_at=now()+interval '9 days' where slug='far-future'");
        jdbc.update("update marketing_campaigns set ends_at=now()-interval '1 second' where slug='expired'");
        jdbc.update("update pricing_coupons set used_count=max_uses where code='USED10'");
        assertThat(slugs(response("/api/v1/marketing/collections").path("items"))).containsExactly("current");
        JsonNode upcoming = response("/api/v1/marketing/collections?phase=UPCOMING");
        assertThat(slugs(upcoming.path("items"))).containsExactly("future");
        assertThat(upcoming.path("items").get(0).path("couponCode").isNull()).isTrue();
        for (String key : List.of("far-future", "expired", "paused", "exhausted", "draft"))
            mvc.perform(get("/api/v1/marketing/collections/" + key)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/marketing/collections?phase=WRONG")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/marketing/collections/current?page=-1")).andExpect(status().isBadRequest());
    }

    @Test
    void collectionProductsUseTheCampaignTargetAndPublicBoundary() throws Exception {
        seedDiscovery();
        insertCampaign("category", "CATEGORY", "discovery", "ACTIVE", "CAT20");
        insertCampaign("product", "PRODUCT", "discovery-a", "ACTIVE", "PRODUCT20");
        JsonNode category = response("/api/v1/marketing/collections/category");
        assertThat(slugs(category.path("products").path("items"))).containsExactlyInAnyOrder("discovery-a", "discovery-b", "discovery-c", "discovery-d");
        assertThat(slugs(response("/api/v1/marketing/collections/product").path("products").path("items"))).containsExactly("discovery-a");
        jdbc.update("update marketing_campaigns set status='PAUSED' where slug='product'");
        mvc.perform(get("/api/v1/marketing/collections/product")).andExpect(status().isNotFound());
        assertThat(response("/api/v1/marketing/collections/category?page=1").path("products").path("items").isEmpty()).isTrue();
    }

    @Test
    void comparisonRequiresTwoToFourDistinctPublishedProductsInTheSameCategory() throws Exception {
        seedDiscovery();
        for (String query : List.of("slug=discovery-a", "slug=discovery-a&slug=discovery-a", "slug=discovery-a&slug=other-product", "slug=a&slug=b&slug=c&slug=d&slug=e"))
            mvc.perform(get("/api/v1/catalog/compare?" + query)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/catalog/compare?slug=discovery-a&slug=hidden-product")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/catalog/compare?slug=discovery-a&slug=missing")).andExpect(status().isNotFound());
        assertThat(response("/api/v1/catalog/compare?slug=discovery-a&slug=discovery-b&slug=discovery-c&slug=discovery-d").size()).isEqualTo(4);
        mvc.perform(get("/api/v1/catalog/compare?slug=discovery-a&slug=discovery-b"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void comparisonExposesActualVariantsAttributesAndFreshPriceWithoutPrivateFields() throws Exception {
        seedDiscovery();
        JsonNode result = response("/api/v1/catalog/compare?slug=discovery-a&slug=discovery-b");
        assertThat(result.get(0).path("product").path("variants").size()).isEqualTo(2);
        assertThat(result.get(0).path("attributes").get(0).path("value").asText()).isEqualTo("20 cm");
        assertThat(result.get(1).path("attributes").size()).isZero();
        assertThat(result.toString()).doesNotContain("erpProductId", "sourceRevision", "b2b_price", "fiyat1");
        jdbc.update("update catalog_skus set public_price=79.95, stock_quantity=0 where sku_code='discovery-a'");
        JsonNode refreshed = response("/api/v1/catalog/compare?slug=discovery-a&slug=discovery-b");
        assertThat(refreshed.get(0).path("product").path("variants").get(0).path("publicPrice").decimalValue()).isEqualByComparingTo("79.95");
        assertThat(refreshed.get(0).path("product").path("variants").get(0).path("stockQuantity").decimalValue()).isEqualByComparingTo("0");
    }

    private void seedDiscovery() {
        jdbc.update("insert into catalog_categories(slug,name) values ('discovery','Keşif'),('other','Diğer')");
        for (String slug : List.of("discovery-a", "discovery-b", "discovery-c", "discovery-d", "hidden-product", "other-product")) {
            Long id = jdbc.queryForObject("""
                insert into catalog_products(erp_product_id,slug,name,is_active,publication_status,published_at)
                values (?, ?, ?, true, ?, now()-interval '1 day') returning id
                """, Long.class, slug, slug, slug, "hidden-product".equals(slug) ? "DRAFT" : "PUBLISHED");
            jdbc.update("insert into catalog_product_categories(product_id,category_id,is_primary) select ?,id,true from catalog_categories where slug=?", id, "other-product".equals(slug) ? "other" : "discovery");
            jdbc.update("""
                insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,public_price,stock_quantity,is_active)
                values (?,?,?,'default',100,5,true)
                """, id, slug, slug);
        }
        jdbc.update("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,public_price,stock_quantity,is_active)
            select id,'discovery-a-large','discovery-a-large','large',150,0,true from catalog_products where slug='discovery-a'
            """);
        jdbc.update("insert into catalog_attributes(code,name,data_type) values ('length','Uzunluk','TEXT')");
        jdbc.update("insert into catalog_product_attribute_values(product_id,attribute_id,value_text) select p.id,a.id,'20 cm' from catalog_products p,catalog_attributes a where p.slug='discovery-a'");
    }

    private List<String> slugs(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.path("slug").asText()));
        return values;
    }

    private JsonNode response(String path) throws Exception {
        String body = mvc.perform(get(path))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        return json.readTree(body);
    }

    private void insertCampaign(
        String slug,
        String scope,
        String targetKey,
        String status,
        String couponCode
    ) {
        OffsetDateTime start = OffsetDateTime.now().minusMinutes(5);
        OffsetDateTime end = OffsetDateTime.now().plusHours(1);
        Long couponId = jdbc.queryForObject("""
            insert into pricing_coupons(
                code, discount_type, discount_value, starts_at, ends_at,
                max_uses, used_count, is_active
            )
            values (?, 'PERCENT', 10.00, ?, ?, 100, 0, ?)
            returning id
            """,
            Long.class,
            couponCode,
            start,
            end,
            "ACTIVE".equals(status)
        );
        jdbc.update("""
            insert into marketing_campaigns(
                name, slug, status, coupon_id, banner_text,
                target_scope, target_key, starts_at, ends_at
            )
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            slug,
            slug,
            status,
            couponId,
            "Kampanya " + slug,
            scope,
            targetKey,
            start,
            end
        );
    }
}
