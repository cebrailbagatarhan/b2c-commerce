package com.harf29.commerce.catalog;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.catalog.admin.AdminCatalogService;
import com.harf29.commerce.catalog.admin.AdminVariantService;
import com.harf29.commerce.staff.StaffService;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest @AutoConfigureMockMvc @Testcontainers
class AdminVariantIntegrationTests {
    @Container @ServiceConnection static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18.6-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r) {
        r.add("staff.bootstrap-email", () -> "variants@example.test");
        r.add("staff.bootstrap-password", () -> "Variant-Test-1234");
        r.add("staff.session-cookie-name", () -> "29harf_staff");
        r.add("staff.cookie-secure", () -> "false");
    }
    @Autowired JdbcTemplate jdbc; @Autowired AdminVariantService variants; @Autowired AdminCatalogService catalog;
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired StaffService staffService;
    @Autowired com.harf29.commerce.catalog.admin.AdminVariantCreationService creation;
    long staff, product, first, second;
    static final String CSRF = "variant-test-csrf-123456789";

    @BeforeEach void seed() {
        staff = jdbc.queryForObject("select id from staff_accounts where normalized_email='variants@example.test'", Long.class);
        jdbc.update("insert into catalog_categories(slug,name,is_active) values ('variant-test','Test',true) on conflict(slug) do nothing");
        String key = UUID.randomUUID().toString();
        product = catalog.create(staff, new AdminCatalogService.ProductInput("Varyant ürünü", "variant-"+key, "Test",
            "Test", "variant-test", "FIRST-"+key, "00000129", new BigDecimal("10.00"), new BigDecimal("5"), new BigDecimal("20"), true)).id();
        first = jdbc.queryForObject("select id from catalog_skus where product_id=?", Long.class, product);
        second = jdbc.queryForObject("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,currency,
                vat_rate,public_price,stock_quantity,is_active,source_kind)
            values (?,? ,?,'blue','00000229','AD','TRY',20,12.50,3,true,'ADMIN') returning id
            """, Long.class, product, "ADMIN-SKU-"+UUID.randomUUID(), "SECOND-"+key);
    }
    Cookie session() { return new Cookie("29harf_staff", staffService.login("variants@example.test","Variant-Test-1234","variant-tests").sessionToken()); }
    String path(long sku) { return "/api/v1/admin/catalog/products/"+product+"/variants/"+sku; }
    AdminVariantService.Edit edit(AdminVariantService.Variant value, String code, boolean active) {
        return new AdminVariantService.Edit(value.version(), code, "0000000456", new BigDecimal("15.25"),
            new BigDecimal("2.125"), new BigDecimal("20"), active);
    }
    @Test void editsOnlySelectedSkuPreservesZerosAndInvalidatesSearchWithAudit() {
        var untouched = variants.detail(product, first);
        var current = variants.detail(product, second);
        var updated = variants.update(staff, product, second, edit(current, "000"+UUID.randomUUID(), false));
        assertThat(updated.version()).isEqualTo(current.version()+1);
        assertThat(updated.barcode()).isEqualTo("0000000456");
        assertThat(updated.active()).isFalse();
        assertThat(updated.stockQuantity()).isEqualByComparingTo("2.125");
        assertThat(variants.detail(product, first)).isEqualTo(untouched);
        assertThat(jdbc.queryForObject("select count(*) from catalog_skus where product_id=?", Integer.class, product)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action='CATALOG_VARIANT_UPDATE' and target_key=?", Integer.class, String.valueOf(second))).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from search_index_outbox where product_id=?", Integer.class, product)).isGreaterThan(0);
    }
    @Test void paginationSearchAndInactiveFilterIncludeRecordsBeyond200() {
        jdbc.update("""
            insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,currency,vat_rate,stock_quantity,is_active,source_kind)
            select ?, 'ADMIN-SKU-BULK-'||?||'-'||n, 'BULK-'||?||'-'||n, 'bulk-'||n,
                case when n=230 then '000230' else null end, 'AD','TRY',20,0,false,'ADMIN'
            from generate_series(1,230) n
            """, product, product, product);
        assertThat(variants.list(product,"","ALL",9,25).items()).hasSize(7);
        assertThat(variants.list(product,"000230","INACTIVE",0,25).items()).hasSize(1);
        assertThat(variants.list(product,"%_","ALL",0,25).items()).isEmpty();
        var ids = new HashSet<Long>();
        for (int page=0; page<10; page++) for (var item: variants.list(product,"","ALL",page,25).items()) assertThat(ids.add(item.id())).isTrue();
        assertThat(ids).hasSize(232);
        assertThatThrownBy(() -> variants.list(product,"","INVALID",0,25)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> variants.list(product,"","ALL",0,101)).isInstanceOf(ResponseStatusException.class);
    }
    @Test void legacyAndInventoryWritersInvalidateAnOpenVariantForm() {
        var current = variants.detail(product, first);
        jdbc.update("update catalog_skus set stock_quantity=stock_quantity-1,updated_at=now() where id=?", first);
        assertThatThrownBy(() -> variants.update(staff,product,first,edit(current,current.skuCode(),true)))
            .isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(variants.detail(product,first).stockQuantity()).isEqualByComparingTo("4");
        assertThat(variants.detail(product,first).version()).isEqualTo(current.version()+1);
    }
    @Test void simultaneousEditsHaveOneWinnerAndOneConflict() throws Exception {
        var original = variants.detail(product,second);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Integer> write = () -> { start.await(); try {
                variants.update(staff,product,second,edit(original,original.skuCode(),false)); return 200;
            } catch(ResponseStatusException e) { return e.getStatusCode().value(); } };
            var a=executor.submit(write); var b=executor.submit(write); start.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
        }
        assertThat(variants.detail(product,second).version()).isEqualTo(original.version()+1);
    }
    @Test void erpOwnershipIsEnforcedAtSkuAndProductLevelAndCannotBeBypassedByLegacyPatch() throws Exception {
        jdbc.update("update catalog_skus set source_kind='ERP' where id=?", first);
        var current=variants.detail(product,first);
        mvc.perform(put(path(first)).cookie(session(),new Cookie(AccountCsrfFilter.COOKIE_NAME,CSRF))
            .header(AccountCsrfFilter.HEADER_NAME,CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(edit(current,"FORBIDDEN",false)))).andExpect(status().isConflict());
        mvc.perform(patch("/api/v1/admin/catalog/products/"+product).cookie(session(),new Cookie(AccountCsrfFilter.COOKIE_NAME,CSRF))
            .header(AccountCsrfFilter.HEADER_NAME,CSRF).contentType(MediaType.APPLICATION_JSON)
            .content("{\"skuCode\":\"FORBIDDEN\"}")).andExpect(status().isConflict());
        assertThat(variants.detail(product,first)).isEqualTo(current);
        jdbc.update("update catalog_products set source_kind='ERP' where id=?",product);
        var manual=variants.detail(product,second);
        assertThatThrownBy(() -> variants.update(staff,product,second,edit(manual,"FORBIDDEN",false))).isInstanceOf(ResponseStatusException.class);
        assertThat(variants.detail(product,second)).isEqualTo(manual);
    }
    @Test void duplicateCodeRollsBackAndHttpErrorDoesNotExposeSql() throws Exception {
        var a=variants.detail(product,first); var b=variants.detail(product,second);
        var result=mvc.perform(put(path(second)).cookie(session(),new Cookie(AccountCsrfFilter.COOKIE_NAME,CSRF))
            .header(AccountCsrfFilter.HEADER_NAME,CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(edit(b,a.skuCode(),false)))).andExpect(status().isConflict()).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("catalog_skus","duplicate key","SQL");
        assertThat(variants.detail(product,second)).isEqualTo(b);
    }
    @Test void decimalsMissingVersionAndControlCharactersAreRejectedWithoutRounding() {
        var current=variants.detail(product,second);
        for (var invalid: List.of(
            new AdminVariantService.Edit(null,current.skuCode(),null,null,BigDecimal.ZERO,BigDecimal.TEN,true),
            new AdminVariantService.Edit(current.version(),current.skuCode(),"bad\ncode",null,BigDecimal.ZERO,BigDecimal.TEN,true),
            new AdminVariantService.Edit(current.version(),current.skuCode(),null,new BigDecimal("1.001"),BigDecimal.ZERO,BigDecimal.TEN,true),
            new AdminVariantService.Edit(current.version(),current.skuCode(),null,BigDecimal.ONE,new BigDecimal("-1"),BigDecimal.TEN,true),
            new AdminVariantService.Edit(current.version(),current.skuCode(),null,BigDecimal.ONE,BigDecimal.ONE,new BigDecimal("101"),true))) {
            assertThatThrownBy(() -> variants.update(staff,product,second,invalid))
                .isInstanceOfSatisfying(ResponseStatusException.class,e -> assertThat(e.getStatusCode().value()).isEqualTo(400));
        }
        assertThat(variants.detail(product,second)).isEqualTo(current);
        var hidden=variants.update(staff,product,second,new AdminVariantService.Edit(current.version(),current.skuCode(),"",null,BigDecimal.ZERO,BigDecimal.TEN,true));
        assertThat(hidden.barcode()).isNull(); assertThat(hidden.publicPrice()).isNull();
    }
    @Test void httpRequiresStaffRoleCsrfAndProductSkuOwnership() throws Exception {
        mvc.perform(get(path(second))).andExpect(status().isUnauthorized());
        var current=variants.detail(product,second);
        mvc.perform(put(path(second)).cookie(session()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(edit(current,current.skuCode(),false)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/catalog/products/9223372036854775807/variants/"+second).cookie(session())).andExpect(status().isNotFound());
        String email="support-"+UUID.randomUUID()+"@example.test";
        long support=jdbc.queryForObject("insert into staff_accounts(email,normalized_email,password_hash,status) select ?,?,password_hash,'ACTIVE' from staff_accounts where id=? returning id",Long.class,email,email,staff);
        jdbc.update("insert into staff_account_roles(staff_account_id,role) values (?,'SUPPORT')",support);
        Cookie cookie=new Cookie("29harf_staff",staffService.login(email,"Variant-Test-1234","roles").sessionToken());
        mvc.perform(get("/api/v1/admin/catalog/products/"+product+"/variants").cookie(cookie)).andExpect(status().isForbidden());
        mvc.perform(put(path(second)).cookie(cookie,new Cookie(AccountCsrfFilter.COOKIE_NAME,CSRF))
            .header(AccountCsrfFilter.HEADER_NAME,CSRF).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(edit(current,current.skuCode(),false)))).andExpect(status().isForbidden());
    }

    @Test void createsChosenCombinationPreservesCodesAndRejectsDuplicateEvenWhenArchived() throws Exception {
        var color=creation.addOption(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.OptionInput("color","Renk","red","Kırmızı"));
        var size=creation.addOption(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.OptionInput("size","Beden","small","Küçük"));
        var input=new com.harf29.commerce.catalog.admin.AdminVariantCreationService.Create(List.of(color.id(),size.id()),"000"+UUID.randomUUID(),"00000123",new BigDecimal("12.50"),BigDecimal.ONE,BigDecimal.TEN,false);
        var result=mvc.perform(post("/api/v1/admin/catalog/products/"+product+"/variants")
            .cookie(session(),new Cookie(AccountCsrfFilter.COOKIE_NAME,CSRF)).header(AccountCsrfFilter.HEADER_NAME,CSRF)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(input))).andExpect(status().isCreated()).andReturn();
        var saved=json.readTree(result.getResponse().getContentAsString());
        assertThat(saved.path("barcode").asText()).isEqualTo("00000123");
        assertThat(saved.path("options").asText()).contains("Renk: Kırmızı","Beden: Küçük");
        assertThat(saved.path("sourceKind").asText()).isEqualTo("ADMIN");
        assertThat(saved.path("active").asBoolean()).isFalse();
        assertThat(saved.path("unit").asText()).isEqualTo("AD");
        var duplicate=new com.harf29.commerce.catalog.admin.AdminVariantCreationService.Create(List.of(size.id(),color.id()),"OTHER-"+UUID.randomUUID(),null,null,BigDecimal.ZERO,BigDecimal.TEN,true);
        assertThatThrownBy(()->creation.create(staff,product,duplicate)).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(jdbc.queryForObject("select count(*) from catalog_skus where product_id=?",Integer.class,product)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action='CATALOG_VARIANT_CREATE' and target_key=?",Integer.class,saved.path("id").asText())).isEqualTo(1);
    }
    @Test void newVariantsEnforceErpOwnershipOptionIdentityAndOneOptionPerAttribute() {
        var red=creation.addOption(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.OptionInput("test-color","Test Renk","red","Kırmızı"));
        var blue=creation.addOption(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.OptionInput("test-color","Test Renk","blue","Mavi"));
        assertThatThrownBy(()->creation.addOption(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.OptionInput("test-color","Test Renk","red","Başka"))).isInstanceOf(ResponseStatusException.class);
        var input=new com.harf29.commerce.catalog.admin.AdminVariantCreationService.Create(List.of(red.id(),blue.id()),"INVALID",null,null,BigDecimal.ZERO,BigDecimal.TEN,false);
        assertThatThrownBy(()->creation.create(staff,product,input)).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(400));
        jdbc.update("update catalog_products set source_kind='ERP' where id=?",product);
        assertThatThrownBy(()->creation.create(staff,product,input)).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThatThrownBy(()->creation.addOption(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.OptionInput("other","Diğer","new","Yeni"))).isInstanceOf(ResponseStatusException.class);
    }
    @Test void concurrentCombinationCreationHasOneWinner() throws Exception {
        var option=creation.addOption(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.OptionInput("concurrent","Eşzamanlı","one","Bir"));
        var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            Callable<Integer> work=()->{start.await();try{
                creation.create(staff,product,new com.harf29.commerce.catalog.admin.AdminVariantCreationService.Create(List.of(option.id()),"CON-"+UUID.randomUUID(),null,null,BigDecimal.ZERO,BigDecimal.TEN,false));return 201;
            }catch(ResponseStatusException e){return e.getStatusCode().value();}};
            var a=pool.submit(work);var b=pool.submit(work);start.countDown();
            assertThat(List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
        }
    }

    @Test void migrationPreservesExistingSkuValuesAndOnlyBackfillsKnownManualSources() throws Exception {
        String schema="upgrade_"+UUID.randomUUID().toString().replace("-","");
        org.flywaydb.core.Flyway.configure().dataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword())
            .schemas(schema).defaultSchema(schema).target("15").load().migrate();
        try (var connection=java.sql.DriverManager.getConnection(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
             var sql=connection.createStatement()) {
            sql.execute("set search_path to "+schema);
            sql.execute("insert into catalog_products(id,erp_product_id,slug,name,source_kind) values (1,'MANUAL','manual','Manual','ADMIN'),(2,'ERP','erp','ERP','ERP')");
            sql.execute("""
                insert into catalog_skus(id,product_id,erp_sku_id,sku_code,variant_key,barcode,public_price,stock_quantity,is_active)
                values (1,1,'ADMIN-SKU-OLD','00129','red','00000129',12.50,3.125,true),
                    (2,1,'UNKNOWN-OLD','00130','blue',null,15.25,0,false),
                    (3,2,'ERP-OLD','00131','default','00000131',23.50,7,true)
                """);
        }
        org.flywaydb.core.Flyway.configure().dataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword())
            .schemas(schema).defaultSchema(schema).load().migrate();
        try (var connection=java.sql.DriverManager.getConnection(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());
             var sql=connection.createStatement()) {
            sql.execute("set search_path to "+schema);
            try (var rows=sql.executeQuery("select * from catalog_skus order by id")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getString("source_kind")).isEqualTo("ADMIN");
                assertThat(rows.getString("sku_code")).isEqualTo("00129"); assertThat(rows.getString("barcode")).isEqualTo("00000129");
                assertThat(rows.getBigDecimal("public_price")).isEqualByComparingTo("12.50");
                assertThat(rows.getBigDecimal("stock_quantity")).isEqualByComparingTo("3.125");
                assertThat(rows.getLong("management_version")).isZero();
                assertThat(rows.next()).isTrue(); assertThat(rows.getString("source_kind")).isEqualTo("ERP");
                assertThat(rows.getBoolean("is_active")).isFalse();
                assertThat(rows.next()).isTrue(); assertThat(rows.getString("source_kind")).isEqualTo("ERP");
                assertThat(rows.getBigDecimal("stock_quantity")).isEqualByComparingTo("7");
                assertThat(rows.next()).isFalse();
            }
            sql.execute("update catalog_skus set stock_quantity=2 where id=1");
            try (var rows=sql.executeQuery("select management_version from catalog_skus where id=1")) {
                assertThat(rows.next()).isTrue(); assertThat(rows.getLong(1)).isEqualTo(1);
            }
        }
    }
}
