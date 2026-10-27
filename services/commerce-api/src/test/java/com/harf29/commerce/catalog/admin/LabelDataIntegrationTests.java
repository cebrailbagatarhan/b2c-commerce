package com.harf29.commerce.catalog.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class LabelDataIntegrationTests {

    static final String CSRF = "label-data-csrf-token";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("staff.bootstrap-email", () -> "label-root@example.test");
        registry.add("staff.bootstrap-password", () -> "LabelRootStrongPass-123");
        registry.add("staff.session-cookie-name", () -> "29harf_staff");
        registry.add("staff.cookie-secure", () -> "false");
        registry.add("account.session-cookie-name", () -> "29harf_customer_labeldata");
        registry.add("notification.worker-enabled", () -> "false");
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;

    private long ean13Sku;
    private long leadingZeroSku;
    private long codeSku;
    private long noBarcodeSku;

    @BeforeEach
    void reset() {
        jdbc.update("delete from staff_sessions");
        jdbc.update("delete from staff_account_roles where staff_account_id in (select id from staff_accounts where normalized_email <> 'label-root@example.test')");
        jdbc.update("delete from staff_accounts where normalized_email <> 'label-root@example.test'");
        jdbc.update("delete from customer_auth_rate_limits");
        jdbc.update("delete from search_index_outbox");
        jdbc.update("delete from catalog_skus");
        jdbc.update("delete from catalog_products");
        jdbc.update("delete from catalog_attributes where code like 'label-test-%'");
        long p1 = product("label-1", "Boyama Kalemi 12'li");
        ean13Sku = sku(p1, "KLM-001", "8690000000008", "129.90");
        leadingZeroSku = sku(p1, "KLM-002", "0012345670", "10.00");
        codeSku = sku(product("label-2", "Defter A4"), "000123", "abc-123", "45.50");
        noBarcodeSku = sku(product("label-3", "Silgi"), "SLG-1", null, null);
    }

    @Test
    void returnsLabelDataWithServerPriceStringCodesAndSymbologyHints() throws Exception {
        Cookie warehouse = login(seed("label-wh@example.test", "WAREHOUSE"));
        JsonNode data = read(mvc.perform(get("/api/v1/admin/labels/data").param("ids", ean13Sku + "," + leadingZeroSku)
            .param("codes", "000123,SLG-1").cookie(warehouse)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(data.path("unknown")).isEmpty();
        JsonNode items = data.path("items");
        assertThat(items).hasSize(4);
        assertThat(items.get(0).path("barcode").asText()).isEqualTo("8690000000008");
        assertThat(items.get(0).path("symbology").asText()).isEqualTo("EAN13");
        assertThat(items.get(0).path("publicPrice").decimalValue()).isEqualByComparingTo("129.90");
        assertThat(items.get(0).path("productName").asText()).isEqualTo("Boyama Kalemi 12'li");
        // Leading zeros are preserved because codes are strings, and a 10-digit code is only CODE128.
        assertThat(items.get(1).path("barcode").asText()).isEqualTo("0012345670");
        assertThat(items.get(1).path("symbology").asText()).isEqualTo("CODE128");
        assertThat(items.get(2).path("skuCode").asText()).isEqualTo("000123");
        assertThat(items.get(2).path("symbology").asText()).isEqualTo("CODE128");
        assertThat(items.get(3).path("barcode").isNull()).isTrue();
        assertThat(items.get(3).path("symbology").isNull()).isTrue();
        assertThat(items.get(3).path("publicPrice").isNull()).isTrue();
    }

    @Test
    void variantOptionsAndSaleUnitMakeSiblingLabelsDistinguishableAndProductExpandsToAllVariants() throws Exception {
        Cookie content = login(seed("label-variant@example.test", "CONTENT"));
        long product = product("label-variant", "Tişört");
        long red = sku(product, "TSH-RED-M", "8690000000015", "100.00");
        long blue = sku(product, "TSH-BLU-L", "8690000000022", "100.00");
        long box = sku(product, "TSH-BOX-12", "8690000000039", "1100.00");
        long color = jdbc.queryForObject("insert into catalog_attributes(code, name, sort_order) values ('label-test-renk', 'Renk', 1) returning id", Long.class);
        long size = jdbc.queryForObject("insert into catalog_attributes(code, name, sort_order) values ('label-test-beden', 'Beden', 2) returning id", Long.class);
        long redOption = option(color, "kirmizi", "Kırmızı");
        long blueOption = option(color, "mavi", "Mavi");
        long mOption = option(size, "m", "M");
        long lOption = option(size, "l", "L");
        // Inserted in reverse attribute order: the label must still list Renk before Beden (attribute sort order).
        jdbc.update("insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?,?,?),(?,?,?)", red, size, mOption, red, color, redOption);
        jdbc.update("insert into catalog_sku_option_values(sku_id, attribute_id, option_id) values (?,?,?),(?,?,?)", blue, color, blueOption, blue, size, lOption);
        jdbc.update("update catalog_skus set sale_unit = 'KUTU', package_quantity = 12 where id = ?", box);

        JsonNode data = read(mvc.perform(get("/api/v1/admin/labels/data").param("productIds", String.valueOf(product))
            .cookie(content)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(data.path("unknown")).isEmpty();
        JsonNode items = data.path("items");
        assertThat(items).extracting(item -> item.path("skuCode").asText()).containsExactly("TSH-RED-M", "TSH-BLU-L", "TSH-BOX-12");
        assertThat(items.get(0).path("variantLabel").asText()).isEqualTo("Renk: Kırmızı, Beden: M");
        assertThat(items.get(1).path("variantLabel").asText()).isEqualTo("Renk: Mavi, Beden: L");
        assertThat(items.get(0).path("saleUnit").asText()).isEqualTo("ADET");
        assertThat(items.get(0).path("packageQuantity").decimalValue()).isEqualByComparingTo("1");
        // A SKU without options has no variant label; a box keeps its unit and quantity so it never looks like a single item.
        assertThat(items.get(2).path("variantLabel").isNull()).isTrue();
        assertThat(items.get(2).path("saleUnit").asText()).isEqualTo("KUTU");
        assertThat(items.get(2).path("packageQuantity").decimalValue()).isEqualByComparingTo("12");

        // The same product requested twice, plus an explicit id of one of its SKUs, never duplicates a label.
        JsonNode again = read(mvc.perform(get("/api/v1/admin/labels/data").param("productIds", product + "," + product)
            .param("ids", String.valueOf(red)).cookie(content)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(again.path("items")).hasSize(3);

        // Search results carry the same variant data.
        JsonNode found = read(mvc.perform(get("/api/v1/admin/labels/skus").param("q", "TSH-BOX").cookie(content))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(found.get(0).path("saleUnit").asText()).isEqualTo("KUTU");

        // Passive SKUs are returned (flagged), so the operator decides; unknown products are listed, bad ids rejected.
        jdbc.update("update catalog_skus set is_active = false where id = ?", blue);
        JsonNode withPassive = read(mvc.perform(get("/api/v1/admin/labels/data").param("productIds", product + ",987654321")
            .cookie(content)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(withPassive.path("items")).hasSize(3);
        assertThat(withPassive.path("items").get(1).path("active").asBoolean()).isFalse();
        assertThat(withPassive.path("unknown")).extracting(JsonNode::asText).containsExactly("ürün 987654321");
        mvc.perform(get("/api/v1/admin/labels/data").param("productIds", "abc").cookie(content)).andExpect(status().isBadRequest());
    }

    @Test
    void productExpansionRefusesMoreThan200SkusInsteadOfTruncating() throws Exception {
        Cookie admin = login("label-root@example.test", "LabelRootStrongPass-123");
        long big = product("label-big", "Büyük ürün");
        jdbc.update("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            select ?, 'ERP-BIG-' || g, 'BIG-' || g, 'big' || g, null, 'AD', 'TRY', 20, 1, 1, true, 1 from generate_series(1, 201) g
            """, big);
        mvc.perform(get("/api/v1/admin/labels/data").param("productIds", String.valueOf(big)).cookie(admin)).andExpect(status().isBadRequest());
        jdbc.update("delete from catalog_skus where sku_code = 'BIG-201'");
        assertThat(read(mvc.perform(get("/api/v1/admin/labels/data").param("productIds", String.valueOf(big)).cookie(admin))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("items")).hasSize(200);
    }

    @Test
    void priceFollowsTheCurrentServerValueNotAnythingTheClientSends() throws Exception {
        Cookie admin = login("label-root@example.test", "LabelRootStrongPass-123");
        jdbc.update("update catalog_skus set public_price = 99.99 where id = ?", ean13Sku);
        JsonNode data = read(mvc.perform(get("/api/v1/admin/labels/data").param("ids", String.valueOf(ean13Sku))
            .param("price", "1.00").cookie(admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(data.path("items").get(0).path("publicPrice").decimalValue()).isEqualByComparingTo("99.99");
    }

    @Test
    void unknownReferencesAreListedNotGuessed() throws Exception {
        Cookie admin = login("label-root@example.test", "LabelRootStrongPass-123");
        JsonNode data = read(mvc.perform(get("/api/v1/admin/labels/data").param("ids", ean13Sku + ",999999").param("codes", "NOPE")
            .cookie(admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(data.path("items")).hasSize(1);
        assertThat(data.path("unknown")).extracting(JsonNode::asText).containsExactly("999999", "NOPE");
        mvc.perform(get("/api/v1/admin/labels/data").param("ids", "abc").cookie(admin)).andExpect(status().isBadRequest());
        String tooMany = String.join(",", java.util.Collections.nCopies(201, "1"));
        mvc.perform(get("/api/v1/admin/labels/data").param("ids", tooMany).cookie(admin)).andExpect(status().isBadRequest());
    }

    @Test
    void searchFindsBySkuCodeBarcodeAndNameAndEscapesWildcards() throws Exception {
        Cookie content = login(seed("label-content@example.test", "CONTENT"));
        assertThat(read(mvc.perform(get("/api/v1/admin/labels/skus").param("q", "KLM-00").cookie(content))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).hasSize(2);
        assertThat(read(mvc.perform(get("/api/v1/admin/labels/skus").param("q", "8690000000008").cookie(content))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).hasSize(1);
        assertThat(read(mvc.perform(get("/api/v1/admin/labels/skus").param("q", "defter").cookie(content))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).hasSize(1);
        assertThat(read(mvc.perform(get("/api/v1/admin/labels/skus").param("q", "%%").cookie(content))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).isEmpty();
        assertThat(read(mvc.perform(get("/api/v1/admin/labels/skus").param("q", "k").cookie(content))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())).isEmpty();
    }

    @Test
    void onlyWarehouseContentManagementAndAdminMayRead() throws Exception {
        for (String role : new String[] {"WAREHOUSE", "CONTENT", "MANAGEMENT"}) {
            Cookie who = login(seed("label-" + role.toLowerCase() + "@example.test", role));
            mvc.perform(get("/api/v1/admin/labels/data").param("ids", String.valueOf(codeSku)).cookie(who)).andExpect(status().isOk());
            mvc.perform(get("/api/v1/admin/labels/skus").param("q", "Defter").cookie(who)).andExpect(status().isOk());
        }
        Cookie support = login(seed("label-support@example.test", "SUPPORT"));
        mvc.perform(get("/api/v1/admin/labels/data").param("ids", String.valueOf(noBarcodeSku)).cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/labels/skus").param("q", "Defter").cookie(support)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/labels/data").param("ids", "1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/labels/skus").param("q", "Defter")).andExpect(status().isUnauthorized());
    }

    // ---- fixtures --------------------------------------------------------

    private int seq;

    private long product(String slug, String name) {
        return jdbc.queryForObject("""
            insert into catalog_products(erp_product_id, slug, name, description, is_active, publication_status, published_at, source_revision)
            values (?, ?, ?, 'Açıklama', true, 'PUBLISHED', now(), 1) returning id
            """, Long.class, "ERP-L-" + slug, slug, name);
    }

    private long sku(long productId, String code, String barcode, String price) {
        int n = ++seq;
        return jdbc.queryForObject("""
            insert into catalog_skus(product_id, erp_sku_id, sku_code, variant_key, barcode, unit, currency, vat_rate, public_price, stock_quantity, is_active, source_revision)
            values (?, ?, ?, ?, ?, 'AD', 'TRY', 20, ?::numeric, 5, true, 1) returning id
            """, Long.class, productId, "ERP-LS-" + n, code, "v" + n, barcode, price);
    }

    private long option(long attributeId, String code, String label) {
        return jdbc.queryForObject("insert into catalog_attribute_options(attribute_id, code, label) values (?,?,?) returning id", Long.class, attributeId, code, label);
    }

    private JsonNode read(String body) throws Exception {
        return json.readTree(body);
    }

    private String seed(String email, String role) {
        Long id = jdbc.queryForObject("""
            insert into staff_accounts(email, normalized_email, password_hash, status)
            values (?, ?, ?, 'ACTIVE') returning id
            """, Long.class, email, email, passwordEncoder.encode("LabelStaffPass-123"));
        jdbc.update("insert into staff_account_roles(staff_account_id, role) values (?, ?)", id, role);
        return email;
    }

    private Cookie login(String email) throws Exception {
        return login(email, "LabelStaffPass-123");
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
}
