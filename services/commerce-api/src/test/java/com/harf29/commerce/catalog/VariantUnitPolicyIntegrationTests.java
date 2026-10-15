package com.harf29.commerce.catalog;

import static org.assertj.core.api.Assertions.*;

import com.harf29.commerce.catalog.admin.AdminCatalogService;
import com.harf29.commerce.catalog.admin.AdminVariantCreationService;
import com.harf29.commerce.catalog.admin.AdminVariantService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** N24 K1: sale unit / package quantity policy, barcode guard and the versioned legacy PATCH. */
@SpringBootTest @Testcontainers
class VariantUnitPolicyIntegrationTests {
    @Container @ServiceConnection static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("staff.bootstrap-email", () -> "units@example.test");
        r.add("staff.bootstrap-password", () -> "Unit-Test-1234");
    }
    @Autowired JdbcTemplate jdbc; @Autowired AdminVariantService variants; @Autowired AdminCatalogService catalog;
    @Autowired AdminVariantCreationService creation;
    long staff, product, first;
    String barcode;

    @BeforeEach void seed() {
        staff = jdbc.queryForObject("select id from staff_accounts where normalized_email='units@example.test'", Long.class);
        jdbc.update("insert into catalog_categories(slug,name,is_active) values ('unit-test','Test',true) on conflict(slug) do nothing");
        String key = UUID.randomUUID().toString();
        barcode = "8" + Math.abs(key.hashCode()) + "0011";
        product = catalog.create(staff, new AdminCatalogService.ProductInput("Birim ürünü", "unit-" + key, "Test", "Test",
            "unit-test", "UNIT-" + key, barcode, new BigDecimal("10.00"), new BigDecimal("5"), new BigDecimal("20"), true)).id();
        first = jdbc.queryForObject("select id from catalog_skus where product_id=?", Long.class, product);
    }

    long option(String code, String label) {
        return creation.addOption(staff, product, new AdminVariantCreationService.OptionInput("unit-" + code, "Seçenek " + code, "v-" + label.toLowerCase(), label)).id();
    }
    AdminVariantCreationService.Create create(long optionId, String code, String unit, BigDecimal quantity) {
        return new AdminVariantCreationService.Create(List.of(optionId), "SKU-" + UUID.randomUUID(), code,
            new BigDecimal("30.00"), BigDecimal.ONE, BigDecimal.TEN, false, unit, quantity);
    }
    static void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, int status) {
        assertThatThrownBy(action).isInstanceOfSatisfying(ResponseStatusException.class,
            e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    @Test void newVariantStoresBoxOfTwelveAndDefaultsToSingleItem() {
        long one = option("a", "Tek"), box = option("b", "Kutu");
        var single = creation.create(staff, product, new AdminVariantCreationService.Create(List.of(one), "SKU-" + UUID.randomUUID(),
            null, null, BigDecimal.ZERO, BigDecimal.TEN, false));
        assertThat(single.saleUnit()).isEqualTo("ADET");
        assertThat(single.packageQuantity()).isEqualByComparingTo("1");
        var boxed = creation.create(staff, product, create(box, "9" + UUID.randomUUID().toString().substring(0, 8), "KUTU", new BigDecimal("12")));
        assertThat(boxed.saleUnit()).isEqualTo("KUTU");
        assertThat(boxed.packageQuantity()).isEqualByComparingTo("12");
        assertThat(boxed.sourceKind()).isEqualTo("ADMIN");
    }

    @Test void sameBarcodeWithDifferentPackageQuantityIsRejectedOnCreateAndEdit() {
        long box = option("c", "Kutu12"), other = option("d", "Kutu6");
        // The product's first SKU owns the barcode as 1 ADET.
        assertStatus(() -> creation.create(staff, product, create(box, barcode, "KUTU", new BigDecimal("12"))), 409);
        String shared = "7" + UUID.randomUUID().toString().substring(0, 10);
        var ok = creation.create(staff, product, create(box, shared, "KUTU", new BigDecimal("12")));
        // Same barcode with the same package content is the existing duplicate-barcode quality case and stays allowed.
        creation.create(staff, product, create(other, shared, "KUTU", new BigDecimal("12")));
        var current = variants.detail(product, ok.id());
        var edit = new AdminVariantService.Edit(current.version(), current.skuCode(), shared, current.publicPrice(),
            current.stockQuantity(), current.vatRate(), current.active(), "KUTU", new BigDecimal("6"));
        assertStatus(() -> variants.update(staff, product, ok.id(), edit), 409);
        assertThat(variants.detail(product, ok.id()).packageQuantity()).isEqualByComparingTo("12");
    }

    @Test void databaseTriggerBlocksBarcodeClashEvenWithoutServiceCheck() {
        assertThatThrownBy(() -> jdbc.update("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,vat_rate,is_active,source_kind,sale_unit,package_quantity)
            values (?,?,?,'trigger',?,'AD',20,false,'ADMIN','KUTU',12)
            """, product, "ADMIN-SKU-" + UUID.randomUUID(), "TRG-" + UUID.randomUUID(), barcode))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void databaseRejectsPackageQuantityOnNonPackageUnit() {
        assertThatThrownBy(() -> jdbc.update("update catalog_skus set package_quantity = 12 where id = ?", first))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update catalog_skus set sale_unit = 'DUZINE' where id = ?", first))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test void editingUnitRequiresQuantityForPackagesAndBumpsVersion() {
        var current = variants.detail(product, first);
        var toBox = new AdminVariantService.Edit(current.version(), current.skuCode(), current.barcode(), current.publicPrice(),
            current.stockQuantity(), current.vatRate(), current.active(), "KUTU", null);
        assertStatus(() -> variants.update(staff, product, first, toBox), 400);
        var valid = new AdminVariantService.Edit(current.version(), current.skuCode(), "6" + UUID.randomUUID().toString().substring(0, 10),
            current.publicPrice(), current.stockQuantity(), current.vatRate(), current.active(), "KUTU", new BigDecimal("24"));
        var saved = variants.update(staff, product, first, valid);
        assertThat(saved.saleUnit()).isEqualTo("KUTU");
        assertThat(saved.packageQuantity()).isEqualByComparingTo("24");
        assertThat(saved.version()).isEqualTo(current.version() + 1);
        // Old clients that omit the unit fields keep the policy.
        var legacy = new AdminVariantService.Edit(saved.version(), saved.skuCode(), saved.barcode(), saved.publicPrice(),
            saved.stockQuantity(), saved.vatRate(), saved.active());
        assertThat(variants.update(staff, product, first, legacy).packageQuantity()).isEqualByComparingTo("24");
    }

    @Test void erpSkuUnitStaysReadOnly() {
        jdbc.update("update catalog_skus set source_kind='ERP' where id=?", first);
        var current = variants.detail(product, first);
        var edit = new AdminVariantService.Edit(current.version(), current.skuCode(), current.barcode(), current.publicPrice(),
            current.stockQuantity(), current.vatRate(), current.active(), "KUTU", new BigDecimal("12"));
        assertStatus(() -> variants.update(staff, product, first, edit), 409);
        assertThat(variants.detail(product, first).saleUnit()).isEqualTo("ADET");
    }

    @Test void legacyProductPatchChecksSkuVersionAndRequiresItWithSeveralVariants() {
        var row = catalog.search("Birim ürünü", "ALL", "ALL", "", "ALL", 0, 100).items().stream()
            .filter(p -> p.id() == product).findFirst().orElseThrow();
        assertThat(row.primarySkuId()).isEqualTo(first);
        assertThat(row.saleUnit()).isEqualTo("ADET");
        long version = row.primarySkuVersion();
        // Single SKU, no version: backwards compatible last-writer-wins.
        catalog.update(staff, product, new AdminCatalogService.ProductPatch(null, null, null, null, null, null, null,
            new BigDecimal("11.00"), null, null, null, null));
        long bumped = jdbc.queryForObject("select management_version from catalog_skus where id=?", Long.class, first);
        assertThat(bumped).isGreaterThan(version);
        // A stale version is a 409 and changes nothing.
        var stale = new AdminCatalogService.ProductPatch(null, null, null, null, null, null, null,
            new BigDecimal("12.00"), null, null, null, null, version);
        assertStatus(() -> catalog.update(staff, product, stale), 409);
        assertThat(jdbc.queryForObject("select public_price from catalog_skus where id=?", BigDecimal.class, first)).isEqualByComparingTo("11.00");
        var fresh = new AdminCatalogService.ProductPatch(null, null, null, null, null, null, null,
            new BigDecimal("12.00"), null, null, null, null, bumped);
        catalog.update(staff, product, fresh);
        // With several variants the unversioned SKU edit is ambiguous and refused.
        creation.create(staff, product, create(option("e", "Ikinci"), null, "ADET", null));
        var unversioned = new AdminCatalogService.ProductPatch(null, null, null, null, null, null, null,
            new BigDecimal("13.00"), null, null, null, null);
        assertStatus(() -> catalog.update(staff, product, unversioned), 409);
        // Non-SKU fields such as the name still need no SKU version.
        catalog.update(staff, product, new AdminCatalogService.ProductPatch("Yeni ad", null, null, null, null, null, null,
            null, null, null, null, null));
    }
}
