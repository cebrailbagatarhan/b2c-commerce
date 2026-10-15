package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** N24 K4: SKU-level list/export, saved filters and required category attributes (V41). */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class CatalogOperationsIntegrationTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");

    static final String CSRF = "catalog-ops-csrf-token";
    static final String ROOT = "ops-root@example.test";
    static final String ROOT_PASSWORD = "OpsRootStrongPass-123";
    static final String STAFF_PASSWORD = "OpsStaffPass-123";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> ROOT);
        registry.add("staff.bootstrap-password", () -> ROOT_PASSWORD);
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_catops");
        registry.add("notification.worker-enabled", () -> "false");
        registry.add("catalog.export.max-skus", () -> "300");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;

    private int seq;

    @BeforeEach
    void reset() {
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from catalog_saved_filters");
        jdbc.update("delete from staff_audit_events");
        jdbc.update("delete from staff_account_roles where staff_account_id in (select id from staff_accounts where normalized_email <> ?)", ROOT);
        jdbc.update("delete from staff_accounts where normalized_email <> ?", ROOT);
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_category_required_attributes");
        jdbc.update("delete from catalog_product_attribute_values");
        jdbc.update("delete from catalog_sku_option_values");
        jdbc.update("delete from catalog_attribute_options");
        jdbc.update("delete from catalog_attributes");
        jdbc.update("delete from catalog_product_images");
        jdbc.update("delete from catalog_product_categories");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_categories");
        jdbc.update("insert into catalog_categories(slug, name) values ('genel', 'Genel')");
        seq = 0;
    }

    // ---- SKU list: real pagination and totals ----------------------------------------------

    @Test
    void skuListPagesPastTwoHundredRowsWithExactTotalsAndStableOrder() throws Exception {
        long big = product("buyuk-urun", "Büyük ürün");
        skus(big, 260, "BIG");
        for (int i = 0; i < 40; i++) skus(product("kucuk-" + i, "Küçük " + i), 1, "SM" + i);
        Cookie content = login(seed("ops-content@example.test", "CONTENT"));

        Set<Long> seen = new HashSet<>();
        long previous = 0;
        JsonNode first = getJson("/api/v1/admin/catalog/skus?size=100&page=0", content);
        assertThat(first.path("total").asLong()).isEqualTo(300);
        for (int page = 0; page < 3; page++) {
            JsonNode result = getJson("/api/v1/admin/catalog/skus?size=100&page=" + page, content);
            assertThat(result.path("total").asLong()).isEqualTo(300);
            for (JsonNode item : result.path("items")) {
                long id = item.path("skuId").asLong();
                assertThat(id).isGreaterThan(previous);
                previous = id;
                assertThat(seen.add(id)).isTrue();
            }
        }
        assertThat(seen).hasSize(300);
        assertThat(getJson("/api/v1/admin/catalog/skus?size=100&page=3", content).path("items")).isEmpty();

        // Keyset: follow nextAfter until the end; same rows, same order.
        List<Long> viaKeyset = new ArrayList<>();
        Long after = null;
        for (int guard = 0; guard < 10; guard++) {
            JsonNode result = getJson("/api/v1/admin/catalog/skus?size=70" + (after == null ? "" : "&after=" + after), content);
            result.path("items").forEach(item -> viaKeyset.add(item.path("skuId").asLong()));
            if (result.path("nextAfter").isNull()) break;
            after = result.path("nextAfter").asLong();
        }
        assertThat(viaKeyset).hasSize(300).doesNotHaveDuplicates().isSorted();

        // Per-product SKU page: the 200-row ceiling is gone.
        JsonNode bigPage = getJson("/api/v1/admin/catalog/products/" + big + "/skus?size=100&page=2", content);
        assertThat(bigPage.path("total").asLong()).isEqualTo(260);
        assertThat(bigPage.path("items")).hasSize(60);
        JsonNode searched = getJson("/api/v1/admin/catalog/products/" + big + "/skus?q=BIG-0259", content);
        assertThat(searched.path("total").asLong()).isEqualTo(1);

        mvc.perform(get("/api/v1/admin/catalog/skus?size=101").cookie(content)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/admin/catalog/skus?page=-1").cookie(content)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/admin/catalog/products/999999/skus").cookie(content)).andExpect(status().isNotFound());
    }

    @Test
    void skuLevelChecksListOnlyTheAffectedSkusAndFiltersCombine() throws Exception {
        long mixed = product("karisik", "Karışık ürün");
        sku(mixed, "MIX-1", "8690000000011", 5);
        sku(mixed, "MIX-2", null, 5);
        sku(mixed, "MIX-3", "  ", 0);
        long dupA = product("cift-a", "Çift A");
        long dupB = product("cift-b", "Çift B");
        sku(dupA, "DUP-A", "8690000000099", 3);
        sku(dupB, "DUP-B", "8690000000099", 3);
        Cookie admin = login(ROOT, ROOT_PASSWORD);

        assertThat(skuCodes(admin, "quality=MISSING_BARCODE")).containsExactlyInAnyOrder("MIX-2", "MIX-3");
        assertThat(skuCodes(admin, "quality=DUPLICATE_BARCODE")).containsExactlyInAnyOrder("DUP-A", "DUP-B");
        assertThat(skuCodes(admin, "quality=NO_STOCK")).containsExactly("MIX-3");
        assertThat(skuCodes(admin, "q=8690000000011")).containsExactly("MIX-1");
        assertThat(skuCodes(admin, "q=%25")).isEmpty(); // literal percent, not a wildcard
        assertThat(skuCodes(admin, "source=ERP&publication=PUBLISHED&category=genel")).hasSize(5);
        assertThat(skuCodes(admin, "source=ADMIN")).isEmpty();
        mvc.perform(get("/api/v1/admin/catalog/skus?quality=NOPE").cookie(admin)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/admin/catalog/skus?source=NOPE").cookie(admin)).andExpect(status().isBadRequest());

        JsonNode row = getJson("/api/v1/admin/catalog/skus?q=MIX-2", admin).path("items").get(0);
        assertThat(row.path("missingBarcode").asBoolean()).isTrue();
        assertThat(row.path("productName").asText()).isEqualTo("Karışık ürün");
    }

    // ---- export ----------------------------------------------------------------------------

    @Test
    void csvExportContainsEveryFilteredSkuNotJustOnePageAndIsFormulaSafe() throws Exception {
        long big = product("export-buyuk", "=HYPERLINK(\"http://x.example\")");
        skus(big, 250, "EXP");
        long zero = product("sifirli", "Sıfırlı ürün");
        sku(zero, "0012345", "0086900000012", 2);
        Cookie admin = login(ROOT, ROOT_PASSWORD);

        var response = mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv").cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentType()).startsWith("text/csv");
        assertThat(response.getHeader("Content-Disposition")).contains("attachment").contains(".csv");
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).startsWith("﻿\"Ürün ID\";\"SKU ID\";\"Ürün adı\"");
        assertThat(body).contains("\"Fiyat (TRY)\"").contains("\"Barkod\"").contains("\"Kontroller\"")
            .contains("\"Birim (ERP)\"").contains("\"Satış birimi\"").contains("\"Paket adedi\"");
        String[] lines = body.split("\r\n");
        assertThat(lines).hasSize(1 + 251); // header + all matching SKUs
        // Leading zeros survive in the file; formulas are neutralised with an apostrophe.
        assertThat(body).contains("\"0012345\"").contains("\"0086900000012\"");
        assertThat(body).contains("\"'=HYPERLINK(\"\"http://x.example\"\")\"");
        assertThat(body).doesNotContain(";\"=HYPERLINK");
        assertThat(response.getHeader("X-Export-Rows")).isEqualTo("251");

        // A filter narrows the export to exactly the filtered rows.
        String filtered = mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv&q=0012345").cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(filtered.split("\r\n")).hasSize(2);

        // Sale unit and package quantity come from the SKU, not from the ERP unit text.
        jdbc.update("update catalog_skus set sale_unit = 'KUTU', package_quantity = 12 where sku_code = '0012345'");
        String packaged = mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv&q=0012345").cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String[] packagedLines = packaged.split("\r\n");
        assertThat(packagedLines[0]).contains("\"Birim (ERP)\";\"Satış birimi\";\"Paket adedi\";\"Fiyat (TRY)\"");
        assertThat(packagedLines[1]).contains("\"Kutu\"").containsPattern("\"Kutu\";\"12(?:[.,]0+)?\";");

        // The export is audited with its filters and row count.
        Map<String, Object> audit = jdbc.queryForMap(
            "select metadata::text as metadata, target_key from staff_audit_events where action = 'CATALOG_SKU_EXPORT' order by id limit 1");
        assertThat(audit.get("metadata").toString()).contains("\"rows\": 251").contains("\"format\": \"csv\"");
    }

    @Test
    void xlsxExportKeepsCodesAsTextAndNeverWritesFormulas() throws Exception {
        long dangerous = product("xlsx-urun", "=1+1");
        sku(dangerous, "0001234", "00000012345670", 1);
        jdbc.update("update catalog_skus set unit = 'KUTU' where sku_code = '0001234'");
        Cookie admin = login(ROOT, ROOT_PASSWORD);

        byte[] file = mvc.perform(get("/api/v1/admin/catalog/skus/export?format=xlsx").cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        Map<String, String> parts = unzip(file);
        assertThat(parts).containsKeys("[Content_Types].xml", "xl/workbook.xml", "xl/styles.xml", "xl/worksheets/sheet1.xml");
        String sheet = parts.get("xl/worksheets/sheet1.xml");
        assertThat(sheet).contains("<t xml:space=\"preserve\">0001234</t>")
            .contains("<t xml:space=\"preserve\">00000012345670</t>")
            .contains("<t xml:space=\"preserve\">=1+1</t>")
            .contains("<t xml:space=\"preserve\">Ürün adı</t>");
        assertThat(sheet).doesNotContain("<f>").doesNotContain("<f ");
        assertThat(sheet).contains("<autoFilter ref=\"A1:V2\"/>");
        // The ERP unit stays under its own label; the sale unit and the package quantity follow it.
        assertThat(sheet).contains("<t xml:space=\"preserve\">Birim (ERP)</t>")
            .contains("<t xml:space=\"preserve\">Satış birimi</t>")
            .contains("<t xml:space=\"preserve\">Paket adedi</t>");
    }

    @Test
    void exportIsRefusedWholeWhenItWouldExceedTheLimitAndHonoursRoles() throws Exception {
        long big = product("cok-buyuk", "Çok büyük");
        skus(big, 301, "OVR");
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        Cookie support = login(seed("ops-support@example.test", "SUPPORT"));
        Cookie management = login(seed("ops-mgmt@example.test", "MANAGEMENT"));

        var refused = mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv").cookie(admin))
            .andExpect(status().isUnprocessableEntity()).andReturn().getResponse();
        assertThat(refused.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("OVR-0001");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'CATALOG_SKU_EXPORT'", Integer.class)).isZero();

        // Narrowing the filter below the limit works.
        mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv&q=OVR-0001").cookie(admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv&q=OVR-0001").cookie(management)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/catalog/skus/export?format=csv")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/catalog/skus?size=10").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/catalog/skus/export?format=pdf&q=OVR-0001").cookie(admin)).andExpect(status().isBadRequest());
    }

    // ---- saved filters ---------------------------------------------------------------------

    @Test
    void savedFiltersArePersonalSharedOnlyByAdminVersionedAndAudited() throws Exception {
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        Cookie ayse = login(seed("ayse-content@example.test", "CONTENT"));
        Cookie can = login(seed("can-content@example.test", "CONTENT"));
        Cookie support = login(seed("ops-support2@example.test", "SUPPORT"));

        JsonNode created = send(post("/api/v1/admin/catalog/saved-filters"), ayse,
            Map.of("name", "  Barkodsuz   yayında ", "filters", Map.of("quality", "MISSING_BARCODE", "publication", "PUBLISHED")), 201);
        long id = created.path("id").asLong();
        assertThat(created.path("name").asText()).isEqualTo("Barkodsuz yayında");
        assertThat(created.path("shared").asBoolean()).isFalse();
        assertThat(created.path("filters").path("quality").asText()).isEqualTo("MISSING_BARCODE");
        assertThat(created.path("filters").path("source").asText()).isEqualTo("ALL"); // defaults filled

        // Private to its owner; another staff member sees neither the filter nor its existence.
        assertThat(getJson("/api/v1/admin/catalog/saved-filters", can)).isEmpty();
        assertThat(getJson("/api/v1/admin/catalog/saved-filters", ayse)).hasSize(1);
        send(put("/api/v1/admin/catalog/saved-filters/" + id), can, Map.of("version", 0, "name", "ele geçirildi"), 404);
        sendNoBody(delete("/api/v1/admin/catalog/saved-filters/" + id), can, 404);
        mvc.perform(get("/api/v1/admin/catalog/saved-filters").cookie(support)).andExpect(status().isForbidden());

        // Same name (case-insensitive) is a conflict; invalid values and unknown keys are rejected.
        send(post("/api/v1/admin/catalog/saved-filters"), ayse, Map.of("name", "BARKODSUZ yayında"), 409);
        send(post("/api/v1/admin/catalog/saved-filters"), ayse, Map.of("name", "x", "filters", Map.of("quality", "NOPE")), 400);
        send(post("/api/v1/admin/catalog/saved-filters"), ayse, Map.of("name", "x", "filters", Map.of("unknown", "1")), 400);
        send(post("/api/v1/admin/catalog/saved-filters"), ayse, Map.of("name", " "), 400);

        // Only an ADMIN can share.
        send(post("/api/v1/admin/catalog/saved-filters"), ayse, Map.of("name", "Herkese", "shared", true), 403);
        send(put("/api/v1/admin/catalog/saved-filters/" + id), ayse, Map.of("version", 0, "shared", true), 403);
        JsonNode shared = send(post("/api/v1/admin/catalog/saved-filters"), admin,
            Map.of("name", "Görseli eksik", "shared", true, "filters", Map.of("quality", "MISSING_IMAGE")), 201);
        long sharedId = shared.path("id").asLong();
        JsonNode canSees = getJson("/api/v1/admin/catalog/saved-filters", can);
        assertThat(canSees).hasSize(1);
        assertThat(canSees.get(0).path("shared").asBoolean()).isTrue();
        assertThat(canSees.get(0).path("mine").asBoolean()).isFalse();
        assertThat(canSees.get(0).path("editable").asBoolean()).isFalse();
        send(put("/api/v1/admin/catalog/saved-filters/" + sharedId), can, Map.of("version", 0, "name", "ben değiştirdim"), 403);
        sendNoBody(delete("/api/v1/admin/catalog/saved-filters/" + sharedId), can, 403);

        // Optimistic version on update; the owner may rename and change the filter.
        JsonNode updated = send(put("/api/v1/admin/catalog/saved-filters/" + id), ayse,
            Map.of("version", 0, "name", "Barkodsuz", "filters", Map.of("quality", "MISSING_BARCODE")), 200);
        assertThat(updated.path("version").asLong()).isEqualTo(1);
        assertThat(updated.path("name").asText()).isEqualTo("Barkodsuz");
        send(put("/api/v1/admin/catalog/saved-filters/" + id), ayse, Map.of("version", 0, "name", "eski sürüm"), 409);
        send(put("/api/v1/admin/catalog/saved-filters/" + id), ayse, Map.of("name", "sürümsüz"), 400);

        // An ADMIN may remove a shared filter; the owner may delete a private one.
        sendNoBody(delete("/api/v1/admin/catalog/saved-filters/" + sharedId), admin, 204);
        sendNoBody(delete("/api/v1/admin/catalog/saved-filters/" + id), ayse, 204);
        assertThat(jdbc.queryForObject("select count(*) from catalog_saved_filters", Integer.class)).isZero();

        // Every change is in the audit trail, with the actor.
        List<String> actions = jdbc.queryForList(
            "select action from staff_audit_events where action like 'CATALOG_SAVED_FILTER_%' order by id", String.class);
        assertThat(actions).containsExactly(
            "CATALOG_SAVED_FILTER_CREATE", "CATALOG_SAVED_FILTER_CREATE", "CATALOG_SAVED_FILTER_UPDATE",
            "CATALOG_SAVED_FILTER_DELETE", "CATALOG_SAVED_FILTER_DELETE");
        assertThat(jdbc.queryForObject("""
            select count(*) from staff_audit_events where action like 'CATALOG_SAVED_FILTER_%' and staff_account_id is not null
            """, Integer.class)).isEqualTo(5);
    }

    @Test
    void aStaffMemberCannotSaveMoreThanTheQuota() throws Exception {
        Cookie ayse = login(seed("quota@example.test", "CONTENT"));
        for (int i = 0; i < CatalogSavedFilterService.MAX_PER_STAFF; i++) {
            send(post("/api/v1/admin/catalog/saved-filters"), ayse, Map.of("name", "Filtre " + i), 201);
        }
        send(post("/api/v1/admin/catalog/saved-filters"), ayse, Map.of("name", "Bir fazla"), 409);
    }

    // ---- required category attributes ------------------------------------------------------

    @Test
    void productsMissingRequiredCategoryAttributesAreFoundAndRulesAreInherited() throws Exception {
        Cookie admin = login(ROOT, ROOT_PASSWORD);
        Cookie content = login(seed("ops-content3@example.test", "CONTENT"));
        long parent = category("elektronik", "Elektronik", null);
        long child = category("telefon", "Telefon", parent);
        long attrWarranty = attribute("garanti", "Garanti süresi");
        long attrColor = attribute("renk", "Renk");
        long attrBrandCode = attribute("model", "Model kodu");

        long complete = product("tam", "Tam ürün");
        long noWarranty = product("garantisiz", "Garantisiz");
        long blankWarranty = product("bos-garanti", "Boş garanti");
        long viaOption = product("renk-secenekli", "Renk seçenekli");
        long uncategorised = product("kategorisiz-urun", "Kategorisiz");
        for (long id : new long[] {complete, noWarranty, blankWarranty, viaOption}) {
            jdbc.update("delete from catalog_product_categories where product_id = ?", id);
            jdbc.update("insert into catalog_product_categories(product_id, category_id, is_primary) values (?, ?, true)", id, child);
        }
        jdbc.update("delete from catalog_product_categories where product_id = ?", uncategorised);
        sku(complete, "T-1", "8690000001", 1);
        sku(noWarranty, "G-1", "8690000002", 1);
        sku(blankWarranty, "B-1", "8690000003", 1);
        long optionSku = sku(viaOption, "R-1", "8690000004", 1);
        value(complete, attrWarranty, "24 ay");
        value(complete, attrColor, "Siyah");
        value(noWarranty, attrColor, "Siyah");
        value(blankWarranty, attrWarranty, "   ");
        value(blankWarranty, attrColor, "Mavi");
        value(viaOption, attrWarranty, "12 ay");
        long optionId = jdbc.queryForObject(
            "insert into catalog_attribute_options(attribute_id, code, label) values (?, 'kirmizi', 'Kırmızı') returning id", Long.class, attrColor);
        jdbc.update("insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?, ?, ?)", optionSku, attrColor, optionId);

        // No requirement yet: nothing is flagged.
        assertThat(productIds(admin, "quality=MISSING_REQUIRED_ATTRIBUTE")).isEmpty();

        // Only ADMIN/MANAGEMENT may define requirements; content staff may read them.
        send(put("/api/v1/admin/catalog/categories/" + parent + "/required-attributes"), content,
            Map.of("attributeIds", List.of(attrWarranty)), 403);
        send(put("/api/v1/admin/catalog/categories/" + parent + "/required-attributes"), admin,
            Map.of("attributeIds", List.of(999999)), 400);
        send(put("/api/v1/admin/catalog/categories/999999/required-attributes"), admin, Map.of("attributeIds", List.of()), 404);

        // Warranty is required on the PARENT category; the child inherits it. Colour is required on the child.
        JsonNode set = send(put("/api/v1/admin/catalog/categories/" + parent + "/required-attributes"), admin,
            Map.of("attributeIds", List.of(attrWarranty)), 200);
        assertThat(set.path("attributes")).hasSize(1);
        send(put("/api/v1/admin/catalog/categories/" + child + "/required-attributes"), admin,
            Map.of("attributeIds", List.of(attrColor)), 200);

        assertThat(productIds(admin, "quality=MISSING_REQUIRED_ATTRIBUTE"))
            .containsExactlyInAnyOrder(noWarranty, blankWarranty);
        // The same set through the product list's quality markers and the SKU list.
        JsonNode flagged = getJson("/api/v1/admin/catalog/products/search?quality=MISSING_REQUIRED_ATTRIBUTE", content);
        assertThat(flagged.path("total").asLong()).isEqualTo(2);
        for (JsonNode item : flagged.path("items")) {
            assertThat(item.path("qualityIssues").toString()).contains("MISSING_REQUIRED_ATTRIBUTE");
        }
        assertThat(getJson("/api/v1/admin/catalog/skus?quality=MISSING_REQUIRED_ATTRIBUTE", content).path("total").asLong()).isEqualTo(2);
        // Complete products and products supplying the attribute as a variant option are not flagged.
        assertThat(getJson("/api/v1/admin/catalog/products/search?q=tam", content).path("items").toString())
            .doesNotContain("MISSING_REQUIRED_ATTRIBUTE");

        JsonNode missing = getJson("/api/v1/admin/catalog/products/" + noWarranty + "/missing-attributes", content);
        assertThat(missing).hasSize(1);
        assertThat(missing.get(0).path("code").asText()).isEqualTo("garanti");
        assertThat(missing.get(0).path("requiredByCategory").asText()).isEqualTo("Elektronik");
        assertThat(getJson("/api/v1/admin/catalog/products/" + complete + "/missing-attributes", content)).isEmpty();
        assertThat(getJson("/api/v1/admin/catalog/products/" + uncategorised + "/missing-attributes", content)).isEmpty();
        mvc.perform(get("/api/v1/admin/catalog/products/999999/missing-attributes").cookie(content)).andExpect(status().isNotFound());

        // Catalog health reports the rule with the same count the drill-down shows.
        JsonNode health = getJson("/api/v1/admin/catalog-health", content);
        JsonNode rule = null;
        for (JsonNode candidate : health.path("rules")) if (candidate.path("code").asText().equals("MISSING_REQUIRED_ATTRIBUTE")) rule = candidate;
        assertThat(rule).isNotNull();
        assertThat(rule.path("count").asLong()).isEqualTo(2);
        assertThat(rule.path("href").asText()).isEqualTo("/urunler?publication=PUBLISHED&quality=MISSING_REQUIRED_ATTRIBUTE");

        // Listing and clearing; changes are audited with what was added and removed.
        JsonNode listed = getJson("/api/v1/admin/catalog/required-attributes", content);
        assertThat(listed).hasSize(2);
        assertThat(getJson("/api/v1/admin/catalog/attributes", content)).hasSize(3);
        send(put("/api/v1/admin/catalog/categories/" + parent + "/required-attributes"), admin, Map.of("attributeIds", List.of()), 200);
        assertThat(productIds(admin, "quality=MISSING_REQUIRED_ATTRIBUTE")).isEmpty(); // child still needs colour; all have it
        assertThat(jdbc.queryForList("select metadata::text from staff_audit_events where action = 'CATALOG_REQUIRED_ATTRIBUTES_UPDATE'", String.class))
            .hasSize(3);
        // Saving an unchanged set writes nothing new.
        send(put("/api/v1/admin/catalog/categories/" + parent + "/required-attributes"), admin, Map.of("attributeIds", List.of()), 200);
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action = 'CATALOG_REQUIRED_ATTRIBUTES_UPDATE'", Integer.class)).isEqualTo(3);
        assertThat(attrBrandCode).isPositive();
    }

    // ---- fixtures --------------------------------------------------------------------------

    private long product(String slug, String name) {
        int n = ++seq;
        Long id = jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active, publication_status, published_at, source_revision)
            values (?, ?, ?, 'Açıklama', true, 'PUBLISHED', now(), 1) returning id
            """, Long.class, "ERP-O-" + n, slug, name);
        jdbc.update("insert into catalog_product_categories(product_id, category_id, is_primary) select ?, id, true from catalog_categories where slug = 'genel'", id);
        return id;
    }

    private long sku(long productId, String code, String barcode, int stock) {
        int n = ++seq;
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, ?, ?, 'AD', 'TRY', 20, 10, ?, true, 1) returning id
            """, Long.class, productId, "ERP-OS-" + n, code, "v-" + n, barcode, stock);
    }

    private void skus(long productId, int count, String prefix) {
        int base = seq;
        seq += count;
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            select ?, 'ERP-OSB-' || ? || '-' || g, ? || '-' || lpad(g::text, 4, '0'), 'v-' || g, '8691' || lpad((? + g)::text, 9, '0'),
                   'AD', 'TRY', 20, 10, 5, true, 1
            from generate_series(1, ?) g
            """, productId, prefix, prefix, base, count);
    }

    private long category(String slug, String name, Long parent) {
        return jdbc.queryForObject("insert into catalog_categories(slug, name, parent_id) values (?, ?, ?) returning id", Long.class, slug, name, parent);
    }

    private long attribute(String code, String name) {
        return jdbc.queryForObject("insert into catalog_attributes(code, name, data_type) values (?, ?, 'TEXT') returning id", Long.class, code, name);
    }

    private void value(long productId, long attributeId, String text) {
        jdbc.update("insert into catalog_product_attribute_values(product_id, attribute_id, value_text) values (?, ?, ?)", productId, attributeId, text);
    }

    private String seed(String email, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode(STAFF_PASSWORD));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        return email;
    }

    // ---- http helpers ----------------------------------------------------------------------

    private JsonNode getJson(String url, Cookie who) throws Exception {
        return json.readTree(mvc.perform(get(url).cookie(who)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private List<String> skuCodes(Cookie who, String query) throws Exception {
        JsonNode result = getJson("/api/v1/admin/catalog/skus?size=100&" + query, who);
        List<String> codes = new ArrayList<>();
        result.path("items").forEach(item -> codes.add(item.path("skuCode").asText()));
        assertThat(result.path("total").asLong()).isEqualTo(codes.size());
        return codes;
    }

    private List<Long> productIds(Cookie who, String query) throws Exception {
        JsonNode result = getJson("/api/v1/admin/catalog/products/search?size=100&" + query, who);
        List<Long> ids = new ArrayList<>();
        result.path("items").forEach(item -> ids.add(item.path("id").asLong()));
        return ids;
    }

    private JsonNode send(MockHttpServletRequestBuilder builder, Cookie who, Object body, int expected) throws Exception {
        String content = mvc.perform(builder.cookie(who).cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
                .header(AccountCsrfFilter.HEADER_NAME, CSRF).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)))
            .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return content.isBlank() ? json.createObjectNode() : json.readTree(content);
    }

    private void sendNoBody(MockHttpServletRequestBuilder builder, Cookie who, int expected) throws Exception {
        mvc.perform(builder.cookie(who).cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF))
            .header(AccountCsrfFilter.HEADER_NAME, CSRF)).andExpect(status().is(expected));
    }

    private Cookie login(String email) throws Exception {
        return login(email, STAFF_PASSWORD);
    }

    private Cookie login(String email, String password) throws Exception {
        String setCookie = mvc.perform(post("/api/v1/admin/auth/login")
            .cookie(new Cookie(AccountCsrfFilter.COOKIE_NAME, CSRF)).header(AccountCsrfFilter.HEADER_NAME, CSRF)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk()).andReturn().getResponse().getHeader("Set-Cookie");
        int start = setCookie.indexOf("29harf_staff=") + "29harf_staff=".length();
        int end = setCookie.indexOf(';', start);
        return new Cookie("29harf_staff", end < 0 ? setCookie.substring(start) : setCookie.substring(start, end));
    }

    private static Map<String, String> unzip(byte[] file) throws Exception {
        Map<String, String> parts = new java.util.LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                parts.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return parts;
    }
}
