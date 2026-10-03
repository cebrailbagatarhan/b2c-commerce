package com.harf29.commerce.preview;

import static org.assertj.core.api.Assertions.assertThat;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(properties = {"preview.catalog.seed=true", "preview.catalog.seed-once=true"})
@Testcontainers
@Transactional
class LocalPreviewCatalogIntegrationTests {
    @Container @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");
    @Autowired JdbcTemplate jdbc;
    @Autowired PreviewCatalogSeeder seeder;

    @Test void restartingPreservesEditsArchivedProductsAndCategoryVisibility() {
        assertThat(jdbc.queryForObject("select count(*) from catalog_products", Long.class)).isEqualTo(28);
        jdbc.update("update catalog_products set name='Yerel değişiklik', publication_status='ARCHIVED' where slug='daily-grid-defter'");
        jdbc.update("update catalog_skus set public_price=12.34, stock_quantity=2 where sku_code='PV-PAPER-01'");
        jdbc.update("update catalog_categories set is_active=false where slug='kirtasiye'");
        seeder.run(new DefaultApplicationArguments(new String[0]));
        assertThat(jdbc.queryForObject("select name from catalog_products where slug='daily-grid-defter'", String.class)).isEqualTo("Yerel değişiklik");
        assertThat(jdbc.queryForObject("select publication_status from catalog_products where slug='daily-grid-defter'", String.class)).isEqualTo("ARCHIVED");
        assertThat(jdbc.queryForObject("select public_price from catalog_skus where sku_code='PV-PAPER-01'", BigDecimal.class)).isEqualByComparingTo("12.34");
        assertThat(jdbc.queryForObject("select stock_quantity from catalog_skus where sku_code='PV-PAPER-01'", BigDecimal.class)).isEqualByComparingTo("2");
        assertThat(jdbc.queryForObject("select is_active from catalog_categories where slug='kirtasiye'", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from platform_metadata where metadata_key='local_preview_catalog_seed'", Long.class)).isEqualTo(1);
    }
}
