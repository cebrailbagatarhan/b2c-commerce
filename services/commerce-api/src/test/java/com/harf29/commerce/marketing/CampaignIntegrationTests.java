package com.harf29.commerce.marketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
