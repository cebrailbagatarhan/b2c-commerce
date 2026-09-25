package com.harf29.commerce.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.harf29.commerce.catalog.sync.CatalogBrandSnapshot;
import com.harf29.commerce.catalog.sync.CatalogProductSnapshot;
import com.harf29.commerce.catalog.sync.CatalogProjectionWriter;
import com.harf29.commerce.catalog.sync.CatalogSkuSnapshot;
import com.harf29.commerce.catalog.sync.CatalogSyncMode;
import com.harf29.commerce.catalog.sync.CatalogSyncRunRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest
@Testcontainers
class ElasticsearchSearchIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    @Container
    static final GenericContainer<?> elasticsearch =
        new GenericContainer<>(DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:8.17.4"))
            .withEnv("discovery.type", "single-node")
            .withEnv("xpack.security.enabled", "false")
            .withEnv("ES_JAVA_OPTS", "-Xms384m -Xmx384m")
            .withExposedPorts(9200)
            .waitingFor(Wait.forHttp("/").forStatusCode(200))
            .withStartupTimeout(Duration.ofMinutes(3));

    @DynamicPropertySource
    static void searchProperties(DynamicPropertyRegistry registry) {
        registry.add("search.elasticsearch.enabled", () -> "true");
        registry.add(
            "search.elasticsearch.base-url",
            () -> "http://" + elasticsearch.getHost() + ":" + elasticsearch.getMappedPort(9200)
        );
        registry.add("search.elasticsearch.alias", () -> "catalog-products-n08-test");
        registry.add("search.elasticsearch.request-timeout-millis", () -> "5000");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SearchIndexRebuildService rebuild;
    @Autowired CatalogSearchService search;
    @Autowired SqlCatalogSearchRepository sqlFallback;
    @Autowired SearchResultHydrator hydrator;
    @Autowired ElasticsearchIndexManager indices;
    @Autowired SearchIndexOutboxRepository outbox;
    @Autowired SearchIndexOutboxWorker outboxWorker;
    @Autowired CatalogProjectionWriter writer;
    @Autowired CatalogSyncRunRepository runs;

    private long paperBrand;
    private long techBrand;
    private long stationery;
    private long electronics;
    private long colorAttribute;
    private long blackOption;
    private long blueOption;
    private long notebookProduct;
    private long notebookSku;

    @BeforeEach
    void seedCatalog() {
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

        for (String index : indices.aliasIndices()) {
            indices.deleteIndex(index);
        }

        paperBrand = insertBrand("paperco", "PaperCo", "ERP-BRAND-PAPER");
        techBrand = insertBrand("tekno", "Tekno", "ERP-BRAND-TECH");
        stationery = insertCategory("kirtasiye", "Kırtasiye", 1);
        electronics = insertCategory("elektronik", "Elektronik", 2);

        colorAttribute = jdbc.queryForObject(
            "insert into catalog_attributes(code, name, data_type, sort_order) values ('renk', 'Renk', 'OPTION', 1) returning id",
            Long.class
        );
        blackOption = jdbc.queryForObject(
            "insert into catalog_attribute_options(attribute_id, code, label, sort_order) values (?, 'siyah', 'Siyah', 1) returning id",
            Long.class,
            colorAttribute
        );
        blueOption = jdbc.queryForObject(
            "insert into catalog_attribute_options(attribute_id, code, label, sort_order) values (?, 'mavi', 'Mavi', 2) returning id",
            Long.class,
            colorAttribute
        );

        notebookProduct = insertProduct(
            "ERP-N08-DEFTER", "cizgili-defter-pro", "Çizgili Defter Pro",
            "Kalın kapaklı çizgili günlük defter", paperBrand, true, "PUBLISHED", 1
        );
        linkCategory(notebookProduct, stationery);
        notebookSku = insertSku(
            notebookProduct, "ERP-N08-SKU-DEFTER", "DEF-TR-01", "8691111111111", "120.00", 1
        );
        linkOption(notebookSku, blackOption);

        long pen = insertProduct(
            "ERP-N08-KALEM", "tukenmez-kalem-mavi", "Tükenmez Kalem Mavi",
            "Akıcı yazım için mavi kalem", paperBrand, true, "PUBLISHED", 2
        );
        linkCategory(pen, stationery);
        long penSku = insertSku(pen, "ERP-N08-SKU-KALEM", "KLM-MAVI", "8692222222222", "80.00", 1);
        linkOption(penSku, blueOption);

        long agenda = insertProduct(
            "ERP-N08-AJANDA", "cizgili-ajanda", "Çizgili Ajanda",
            "Planlama için çizgili ajanda", paperBrand, true, "PUBLISHED", 3
        );
        linkCategory(agenda, stationery);
        long agendaSku = insertSku(agenda, "ERP-N08-SKU-AJANDA", "AJN-01", "8694444444444", "160.00", 1);
        linkOption(agendaSku, blackOption);

        long keyboard = insertProduct(
            "ERP-N08-KEYBOARD", "kablosuz-klavye-tr", "Kablosuz Klavye Türkçe",
            "Türkçe Q dizilim kompakt klavye", techBrand, true, "PUBLISHED", 4
        );
        linkCategory(keyboard, electronics);
        long keyboardSku = insertSku(
            keyboard, "ERP-N08-SKU-KEYBOARD", "KEY-TR-01", "8693333333333", "900.00", 1
        );
        linkOption(keyboardSku, blackOption);

        long hidden = insertProduct(
            "ERP-N08-HIDDEN", "gizli-cizgili-urun", "Gizli Çizgili Ürün",
            "Arama indeksine asla girmemeli", paperBrand, true, "DRAFT", 5
        );
        linkCategory(hidden, stationery);
        long hiddenSku = insertSku(hidden, "ERP-N08-SKU-HIDDEN", "HIDDEN-01", "8695555555555", "10.00", 1);
        linkOption(hiddenSku, blackOption);
    }

    @Test
    void turkishSearchFiltersStablePaginationReindexOutboxAndFallbackWorkTogether() {
        SearchIndexRebuildService.RebuildResult firstBuild = rebuild.rebuild();
        assertThat(firstBuild.indexedDocuments()).isEqualTo(4);
        assertThat(indices.aliasIndices()).containsExactly(firstBuild.index());

        CatalogSearchResponse asciiTurkish = search.search(query(
            "cizgili", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 0, 10
        ));
        assertThat(asciiTurkish.source()).isEqualTo("ELASTICSEARCH");
        assertThat(asciiTurkish.items()).extracting(item -> item.name())
            .contains("Çizgili Defter Pro", "Çizgili Ajanda")
            .doesNotContain("Gizli Çizgili Ürün");

        CatalogSearchResponse typo = search.search(query(
            "cizgilli", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 0, 10
        ));
        assertThat(typo.items()).extracting(item -> item.name()).contains("Çizgili Defter Pro");

        CatalogSearchResponse sku = search.search(query(
            "KEY-TR-01", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 0, 10
        ));
        assertThat(sku.items()).extracting(item -> item.name()).containsExactly("Kablosuz Klavye Türkçe");

        CatalogSearchResponse barcode = search.search(query(
            "8693333333333", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 0, 10
        ));
        assertThat(barcode.items()).extracting(item -> item.name()).containsExactly("Kablosuz Klavye Türkçe");

        CatalogSearchResponse combined = search.search(query(
            "",
            List.of("kirtasiye"),
            List.of("paperco"),
            null,
            new BigDecimal("130.00"),
            Map.of("renk", List.of("siyah")),
            CatalogSearchSort.PRICE_ASC,
            0,
            10
        ));
        assertThat(combined.items()).extracting(item -> item.name()).containsExactly("Çizgili Defter Pro");

        CatalogSearchResponse page0 = search.search(query(
            "cizgili", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 0, 1
        ));
        CatalogSearchResponse page1 = search.search(query(
            "cizgili", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 1, 1
        ));
        assertThat(page0.totalItems()).isEqualTo(2);
        assertThat(page1.totalItems()).isEqualTo(2);
        assertThat(page0.items()).hasSize(1);
        assertThat(page1.items()).hasSize(1);
        assertThat(page0.items().getFirst().slug()).isNotEqualTo(page1.items().getFirst().slug());

        assertThat(search.suggest("çiz", 5))
            .anyMatch(value -> value.contains("Çizgili"));

        long newProduct = insertProduct(
            "ERP-N08-NEW", "yeni-cizim-kalemi", "Yeni Çizim Kalemi",
            "Yeni indeks neslinde görünür", paperBrand, true, "PUBLISHED", 6
        );
        linkCategory(newProduct, stationery);
        long newSku = insertSku(newProduct, "ERP-N08-SKU-NEW", "CIZ-NEW", "8696666666666", "110.00", 1);
        linkOption(newSku, blackOption);

        SearchIndexRebuildService.RebuildResult secondBuild = rebuild.rebuild();
        assertThat(secondBuild.index()).isNotEqualTo(firstBuild.index());
        assertThat(secondBuild.indexedDocuments()).isEqualTo(5);
        assertThat(indices.aliasIndices()).containsExactly(secondBuild.index());
        assertThat(search.search(query(
            "çizim", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 0, 10
        )).items()).extracting(item -> item.name()).contains("Yeni Çizim Kalemi");

        long syncRunId = runs.start("n08-test", CatalogSyncMode.DELTA, "W-1");
        writer.apply(syncRunId, new CatalogProductSnapshot(
            "ERP-N08-DEFTER",
            "Yenilenmiş Çizgili Defter",
            new CatalogBrandSnapshot("ERP-BRAND-PAPER", "PaperCo"),
            true,
            2,
            "v2",
            Instant.parse("2026-09-25T13:00:00Z"),
            List.of(new CatalogSkuSnapshot(
                "ERP-N08-SKU-DEFTER",
                "DEF-TR-01",
                "default",
                "8691111111111",
                "AD",
                "TRY",
                new BigDecimal("20.00"),
                new BigDecimal("130.00"),
                null,
                new BigDecimal("8.000"),
                true,
                2,
                "v2",
                Instant.parse("2026-09-25T13:00:00Z")
            ))
        ));

        assertThat(outbox.readyCount()).isEqualTo(1);
        assertThat(outboxWorker.runOnce("n08-worker")).isTrue();
        assertThat(search.search(query(
            "yenilenmis", List.of(), List.of(), null, null, Map.of(), CatalogSearchSort.RELEVANCE, 0, 10
        )).items()).extracting(item -> item.name()).contains("Yenilenmiş Çizgili Defter");

        CatalogSearchEngine downEngine = new CatalogSearchEngine() {
            @Override
            public CatalogSearchEngineResult search(CatalogSearchQuery query) {
                throw new SearchEngineUnavailableException("simulated outage");
            }

            @Override
            public List<String> suggest(String query, int limit) {
                throw new SearchEngineUnavailableException("simulated outage");
            }
        };
        CatalogSearchService fallbackService =
            new CatalogSearchService(downEngine, sqlFallback, hydrator);

        CatalogSearchResponse fallback = fallbackService.search(query(
            "cizgili", List.of("kirtasiye"), List.of(), null, null,
            Map.of(), CatalogSearchSort.RELEVANCE, 0, 10
        ));
        assertThat(fallback.source()).isEqualTo("SQL_FALLBACK");
        assertThat(fallback.items()).extracting(item -> item.name())
            .contains("Yenilenmiş Çizgili Defter", "Çizgili Ajanda")
            .doesNotContain("Gizli Çizgili Ürün");
    }

    private CatalogSearchQuery query(
        String q,
        List<String> categories,
        List<String> brands,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        Map<String, List<String>> attributes,
        CatalogSearchSort sort,
        int page,
        int size
    ) {
        return new CatalogSearchQuery(
            q, categories, brands, minPrice, maxPrice, attributes, sort, page, size
        );
    }

    private long insertBrand(String slug, String name, String externalId) {
        return jdbc.queryForObject(
            "insert into catalog_brands(slug, name, erp_external_id) values (?, ?, ?) returning id",
            Long.class,
            slug,
            name,
            externalId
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
        String description,
        long brandId,
        boolean active,
        String status,
        long order
    ) {
        return jdbc.queryForObject("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description,
                is_active, publication_status, published_at, source_revision, external_version
            )
            values (?, ?, ?, ?, ?, ?, ?,
                    case when ? = 'PUBLISHED' then now() - (? * interval '1 minute') else null end,
                    1, 'v1')
            returning id
            """,
            Long.class,
            erpId,
            slug,
            brandId,
            name,
            description,
            active,
            status,
            status,
            order
        );
    }

    private void linkCategory(long productId, long categoryId) {
        jdbc.update(
            "insert into catalog_product_categories(product_id, category_id, sort_order, is_primary) values (?, ?, 0, true)",
            productId,
            categoryId
        );
    }

    private long insertSku(
        long productId,
        String erpSkuId,
        String skuCode,
        String barcode,
        String price,
        long revision
    ) {
        return jdbc.queryForObject("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active,
                source_revision, external_version
            )
            values (?, ?, ?, 'default', ?, 'AD', 'TRY', 20.00, ?, 10.000, true, ?, 'v1')
            returning id
            """,
            Long.class,
            productId,
            erpSkuId,
            skuCode,
            barcode,
            new BigDecimal(price),
            revision
        );
    }

    private void linkOption(long skuId, long optionId) {
        jdbc.update(
            "insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?, ?, ?)",
            skuId,
            colorAttribute,
            optionId
        );
    }
}
