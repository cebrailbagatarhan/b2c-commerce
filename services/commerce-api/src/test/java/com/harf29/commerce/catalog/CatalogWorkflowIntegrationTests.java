package com.harf29.commerce.catalog;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.harf29.commerce.catalog.admin.*;
import com.harf29.commerce.account.AccountCsrfFilter;
import com.harf29.commerce.operations.AdminWorkQueueController;
import com.harf29.commerce.search.*;
import com.harf29.commerce.staff.*;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest @AutoConfigureMockMvc
class CatalogWorkflowIntegrationTests {
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("staff.bootstrap-email",()->"workflow@example.test");r.add("staff.bootstrap-password",()->"Workflow-Test-1234");
        r.add("staff.session-cookie-name",()->"29harf_staff");r.add("staff.cookie-secure",()->"false");
    }
    @Autowired JdbcTemplate jdbc; @Autowired AdminCatalogService catalog; @Autowired AdminCatalogImportService imports;
    @Autowired AdminVariantService variants; @Autowired AdminVariantCreationService creation;
    @Autowired AdminWorkQueueController queue; @Autowired CatalogFacetController facets; @Autowired SqlCatalogSearchRepository search;
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired StaffService staffService;
    long staff,product,sku;String key,code;
    @BeforeEach void seed(){
        staff=jdbc.queryForObject("select id from staff_accounts where normalized_email='workflow@example.test'",Long.class);
        jdbc.update("insert into catalog_categories(slug,name,is_active) values ('workflow','Workflow',true) on conflict(slug) do nothing");
        key=UUID.randomUUID().toString();code="000"+key;
        product=catalog.create(staff,new AdminCatalogService.ProductInput("Çizgili Defter "+key,"workflow-"+key,"Test","Workflow","workflow",code,null,new BigDecimal("10"),BigDecimal.ONE,BigDecimal.TEN,true)).id();
        sku=jdbc.queryForObject("select id from catalog_skus where product_id=?",Long.class,product);
    }
    AdminCatalogImportService.Row update(){return new AdminCatalogImportService.Row(code,"000"+key,"15,25","2.125","20","","","","","");}
    AdminCatalogImportService.Row create(String suffix){return new AdminCatalogImportService.Row("NEW-"+suffix,"","9.99","4","20","Yeni ürün","import-"+suffix,"workflow","Workflow","");}
    void conflict(Runnable action){assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));}
    @Test void previewWritesNoCatalogAndApplyIsAtomicDraftAndIdempotent(){
        var preview=imports.preview(staff,List.of(update(),create(key)));assertThat(preview.valid()).isTrue();
        assertThat(variants.detail(product,sku).publicPrice()).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("select count(*) from catalog_products where slug=?",Integer.class,"import-"+key)).isZero();
        assertThat(imports.apply(staff,preview.id()).status()).isEqualTo("APPLIED");
        assertThat(imports.apply(staff,preview.id()).status()).isEqualTo("APPLIED");
        var saved=variants.detail(product,sku);assertThat(saved.barcode()).isEqualTo("000"+key);assertThat(saved.stockQuantity()).isEqualByComparingTo("2.125");assertThat(saved.publicPrice()).isEqualByComparingTo("15.25");
        assertThat(jdbc.queryForObject("select publication_status from catalog_products where slug=?",String.class,"import-"+key)).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("select count(*) from staff_audit_events where action='CATALOG_IMPORT_APPLY' and target_key=?",Integer.class,preview.id().toString())).isEqualTo(1);
    }
    @Test void thousandRowImportIsReviewedAndAppliedInOneTransactionAndMoreIsRefused(){
        List<AdminCatalogImportService.Row> rows=new ArrayList<>();
        rows.add(update());
        for(int n=1;n<AdminCatalogImportService.MAX_ROWS;n++)rows.add(create(key+"-"+n));
        assertThat(rows).hasSize(1000);
        long started=System.nanoTime();
        var preview=imports.preview(staff,rows);
        assertThat(preview.valid()).as(preview.lines().stream().flatMap(l->l.errors().stream()).findFirst().orElse("")).isTrue();
        assertThat(preview.lines()).hasSize(1000);
        assertThat(jdbc.queryForObject("select count(*) from catalog_products where slug like ?",Integer.class,"import-"+key+"-%")).isZero();
        assertThat(imports.apply(staff,preview.id()).status()).isEqualTo("APPLIED");
        long seconds=(System.nanoTime()-started)/1_000_000_000L;
        assertThat(jdbc.queryForObject("select count(*) from catalog_products where slug like ? and publication_status='DRAFT'",Integer.class,"import-"+key+"-%")).isEqualTo(999);
        assertThat(variants.detail(product,sku).publicPrice()).isEqualByComparingTo("15.25");
        assertThat(imports.apply(staff,preview.id()).status()).isEqualTo("APPLIED");
        assertThat(jdbc.queryForObject("select count(*) from catalog_products where slug like ?",Integer.class,"import-"+key+"-%")).isEqualTo(999);
        System.out.println("1000-row import preview+apply took "+seconds+" s");
        rows.add(create(key+"-over"));
        assertThatThrownBy(()->imports.preview(staff,rows)).isInstanceOfSatisfying(ResponseStatusException.class,e->{assertThat(e.getStatusCode().value()).isEqualTo(400);assertThat(e.getReason()).contains("1–1000");});
    }
    @Test void thousandRowImportWithOneBadRowInTheMiddleAppliesNothing(){
        List<AdminCatalogImportService.Row> rows=new ArrayList<>();
        for(int n=0;n<1000;n++)rows.add(n==500?create(key+"-0"):create(key+"-"+n));
        rows.set(500,new AdminCatalogImportService.Row("NEW-"+key+"-500","","9,999","4","20","Hatalı","import-"+key+"-500","workflow","Workflow",""));
        var preview=imports.preview(staff,rows);
        assertThat(preview.valid()).isFalse();
        assertThat(preview.lines().stream().filter(l->!l.errors().isEmpty()).map(AdminCatalogImportService.Line::row)).containsExactly(502);
        conflict(()->imports.apply(staff,preview.id()));
        assertThat(jdbc.queryForObject("select count(*) from catalog_products where slug like ?",Integer.class,"import-"+key+"-%")).isZero();
    }
    @Test void staleUnappliedPreviewsAreDeletedButAppliedAndRecentOnesStay(){
        var applied=imports.preview(staff,List.of(update()));imports.apply(staff,applied.id());
        var oldUnapplied=imports.preview(staff,List.of(update()));var recentExpired=imports.preview(staff,List.of(update()));
        jdbc.update("update catalog_import_previews set expires_at=now()-interval '2 days' where id=?",oldUnapplied.id());
        jdbc.update("update catalog_import_previews set expires_at=now()-interval '2 hours' where id=?",recentExpired.id());
        jdbc.update("update catalog_import_previews set expires_at=now()-interval '3 days' where id=?",applied.id());
        imports.preview(staff,List.of(update()));
        assertThat(jdbc.queryForObject("select count(*) from catalog_import_previews where id=?",Integer.class,oldUnapplied.id())).isZero();
        assertThat(jdbc.queryForObject("select count(*) from catalog_import_previews where id=?",Integer.class,recentExpired.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from catalog_import_previews where id=?",Integer.class,applied.id())).isEqualTo(1);
        assertThat(imports.apply(staff,applied.id()).status()).isEqualTo("APPLIED");
    }
    @Test void stalePreviewExpiryAndWrongOwnerCannotApplyAnyRow(){
        var preview=imports.preview(staff,List.of(create(key),update()));
        assertThatThrownBy(()->imports.apply(staff+9999,preview.id())).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(404));
        jdbc.update("update catalog_skus set stock_quantity=7 where id=?",sku);conflict(()->imports.apply(staff,preview.id()));
        assertThat(jdbc.queryForObject("select count(*) from catalog_products where slug=?",Integer.class,"import-"+key)).isZero();
        var expired=imports.preview(staff,List.of(update()));jdbc.update("update catalog_import_previews set expires_at=now()-interval '1 second' where id=?",expired.id());conflict(()->imports.apply(staff,expired.id()));
    }
    @Test void duplicatesInvalidNumbersAndErpArePreviewErrors(){
        assertThat(imports.preview(staff,List.of(update(),update())).valid()).isFalse();
        var bad=new AdminCatalogImportService.Row(code,"","1.001","1","20","","","","","");
        var invalid=imports.preview(staff,List.of(bad));assertThat(invalid.valid()).isFalse();conflict(()->imports.apply(staff,invalid.id()));
        jdbc.update("update catalog_skus set source_kind='ERP' where id=?",sku);
        assertThat(imports.preview(staff,List.of(update())).lines().getFirst().errors()).anyMatch(e->e.contains("Netsis"));
    }
    @Test void lateDatabaseConflictRollsBackEarlierRows(){
        // A brand slug collision occurs during create, after the valid update was attempted.
        jdbc.update("insert into catalog_brands(slug,name) values (?,?)","collision-"+key,"Original "+key);
        var newRow=new AdminCatalogImportService.Row("BRAND-"+key,"","1","1","20","Collision","collision-"+key,"workflow","Collision "+key,"");
        var preview=imports.preview(staff,List.of(update(),newRow));assertThat(preview.valid()).isTrue();
        assertThatThrownBy(()->imports.apply(staff,preview.id())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(variants.detail(product,sku).publicPrice()).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("select status from catalog_import_previews where id=?",String.class,preview.id())).isEqualTo("PREVIEW");
    }
    @Test void importHttpRequiresStaffCsrfAndContentRole() throws Exception {
        String path="/api/v1/admin/catalog/imports/preview",body=json.writeValueAsString(List.of(update()));
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        var session=new Cookie("29harf_staff",staffService.login("workflow@example.test","Workflow-Test-1234","workflow").sessionToken());
        mvc.perform(post(path).cookie(session).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        String token="workflow-csrf-1234567890";
        mvc.perform(post(path).cookie(session,new Cookie(AccountCsrfFilter.COOKIE_NAME,token)).header(AccountCsrfFilter.HEADER_NAME,token).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        jdbc.update("delete from staff_account_roles where staff_account_id=?",staff);jdbc.update("insert into staff_account_roles(staff_account_id,role) values (?,'SUPPORT')",staff);
        try{mvc.perform(post(path).cookie(session,new Cookie(AccountCsrfFilter.COOKIE_NAME,token)).header(AccountCsrfFilter.HEADER_NAME,token).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());}
        finally{jdbc.update("delete from staff_account_roles where staff_account_id=?",staff);jdbc.update("insert into staff_account_roles(staff_account_id,role) values (?,'ADMIN')",staff);}
    }
    @Test void categoryFacetsAndTypoSearchExcludeDraftAndInactiveVariants(){
        var option=creation.addOption(staff,product,new AdminVariantCreationService.OptionInput("workflow-color","Renk","blue","Mavi"));
        var v=creation.create(staff,product,new AdminVariantCreationService.Create(List.of(option.id()),"BLUE-"+key,null,BigDecimal.ONE,BigDecimal.ONE,BigDecimal.TEN,true));
        assertThat(facets.facets("workflow").attributes()).extracting(CatalogFacetController.Choice::value).contains("workflow-color:blue");
        assertThat(facets.facets("missing-category").brands()).isEmpty();
        var query=new CatalogSearchQuery("defterr",List.of("workflow"),List.of(),null,null,Map.of(),CatalogSearchSort.RELEVANCE,0,60);
        assertThat(search.search(query).productIds()).contains(product);
        jdbc.update("update catalog_skus set is_active=false where id=?",v.id());
        assertThat(facets.facets("workflow").attributes()).extracting(CatalogFacetController.Choice::value).doesNotContain("workflow-color:blue");
        jdbc.update("update catalog_products set publication_status='DRAFT' where id=?",product);
        assertThat(search.search(query).productIds()).doesNotContain(product);
        assertThat(search.search(new CatalogSearchQuery("%",List.of(),List.of(),null,null,Map.of(),CatalogSearchSort.RELEVANCE,0,60)).productIds()).isEmpty();
    }
    // ---- 6. tur: sale unit and package quantity columns in the import --------------------------------------
    AdminCatalogImportService.Row withUnit(AdminCatalogImportService.Row r,String unit,String quantity){
        return new AdminCatalogImportService.Row(r.skuCode(),r.barcode(),r.publicPrice(),r.stockQuantity(),r.vatRate(),r.name(),r.slug(),r.categorySlug(),r.brandName(),r.description(),unit,quantity);
    }
    AdminCatalogImportService.Row plainUpdate(){return withUnit(new AdminCatalogImportService.Row(code,"","10","1","10","","","","",""),"","");}
    void setUnit(String unit,String quantity){
        var v=variants.detail(product,sku);
        variants.update(staff,product,sku,new AdminVariantService.Edit(v.version(),v.skuCode(),v.barcode(),v.publicPrice(),v.stockQuantity(),v.vatRate(),v.active(),unit,new BigDecimal(quantity)));
    }
    List<String> errorsOf(AdminCatalogImportService.Row row){return imports.preview(staff,List.of(row)).lines().getFirst().errors();}
    @Test void blankUnitColumnsKeepTheExistingUnitAndPreviewShowsUnitChanges(){
        setUnit("KUTU","6");
        var keep=imports.preview(staff,List.of(plainUpdate()));assertThat(keep.valid()).isTrue();
        var line=keep.lines().getFirst();
        assertThat(line.before()).containsEntry("saleUnit","KUTU").containsEntry("packageQuantity","6.000");
        assertThat(line.after()).containsEntry("saleUnit","KUTU").containsEntry("packageQuantity","6.000");
        imports.apply(staff,keep.id());
        assertThat(variants.detail(product,sku).saleUnit()).isEqualTo("KUTU");

        var change=imports.preview(staff,List.of(withUnit(plainUpdate(),"paket","24")));assertThat(change.valid()).isTrue();
        assertThat(change.lines().getFirst().before()).containsEntry("saleUnit","KUTU").containsEntry("packageQuantity","6.000");
        assertThat(change.lines().getFirst().after()).containsEntry("saleUnit","PAKET").containsEntry("packageQuantity","24.000");
        assertThat(variants.detail(product,sku).saleUnit()).isEqualTo("KUTU"); // preview writes nothing
        imports.apply(staff,change.id());
        var saved=variants.detail(product,sku);assertThat(saved.saleUnit()).isEqualTo("PAKET");assertThat(saved.packageQuantity()).isEqualByComparingTo("24");

        // Only the quantity given: the unit stays, the quantity changes.
        imports.apply(staff,imports.preview(staff,List.of(withUnit(plainUpdate(),"","12"))).id());
        assertThat(variants.detail(product,sku).packageQuantity()).isEqualByComparingTo("12");

        // Back to a plain unit with a blank quantity: quantity becomes 1.
        imports.apply(staff,imports.preview(staff,List.of(withUnit(plainUpdate(),"ADET",""))).id());
        saved=variants.detail(product,sku);assertThat(saved.saleUnit()).isEqualTo("ADET");assertThat(saved.packageQuantity()).isEqualByComparingTo("1");
    }
    @Test void unitColumnsFollowTheVariantEditorRules(){
        // Existing SKU is ADET/1.
        assertThat(errorsOf(withUnit(plainUpdate(),"","3"))).anyMatch(e->e.contains("ADET biriminde paket adedi 1 olmalı"));
        assertThat(errorsOf(withUnit(plainUpdate(),"KG","2"))).anyMatch(e->e.contains("KG biriminde paket adedi 1 olmalı"));
        assertThat(errorsOf(withUnit(plainUpdate(),"KUTU",""))).anyMatch(e->e.contains("paket adedini de girin"));
        assertThat(errorsOf(withUnit(plainUpdate(),"DESTE","2"))).anyMatch(e->e.contains("Geçersiz satış birimi"));
        assertThat(errorsOf(withUnit(plainUpdate(),"KUTU","0"))).anyMatch(e->e.contains("sıfırdan büyük"));
        assertThat(errorsOf(withUnit(plainUpdate(),"KUTU","1.2345"))).anyMatch(e->e.contains("Paket adedi"));
        assertThat(errorsOf(withUnit(plainUpdate(),"KUTU","-2"))).anyMatch(e->e.contains("Paket adedi"));
        var ok=imports.preview(staff,List.of(withUnit(plainUpdate(),"koli","6")));assertThat(ok.valid()).isTrue();
        // An invalid row blocks the whole apply, nothing is written.
        var bad=imports.preview(staff,List.of(withUnit(plainUpdate(),"KUTU","8"),withUnit(new AdminCatalogImportService.Row("NEWU-"+key,"","1","1","20","Birim","unit-"+key,"workflow","Workflow",""),"GRAM","2")));
        assertThat(bad.valid()).isFalse();conflict(()->imports.apply(staff,bad.id()));
        assertThat(variants.detail(product,sku).saleUnit()).isEqualTo("ADET");
    }
    @Test void newSkuDefaultsToAdetOneOrTakesTheGivenPackageUnit(){
        var plain=withUnit(create("p"+key),"","");
        var boxed=withUnit(create("b"+key),"KUTU","12");
        var preview=imports.preview(staff,List.of(plain,boxed));assertThat(preview.valid()).isTrue();
        assertThat(preview.lines().get(0).after()).containsEntry("saleUnit","ADET").containsEntry("packageQuantity","1.000");
        assertThat(preview.lines().get(1).after()).containsEntry("saleUnit","KUTU").containsEntry("packageQuantity","12.000");
        imports.apply(staff,preview.id());
        assertThat(jdbc.queryForObject("select sale_unit||':'||package_quantity from catalog_skus where sku_code=?",String.class,"NEW-p"+key)).isEqualTo("ADET:1.000");
        assertThat(jdbc.queryForObject("select sale_unit||':'||package_quantity from catalog_skus where sku_code=?",String.class,"NEW-b"+key)).isEqualTo("KUTU:12.000");
        assertThat(errorsOf(withUnit(create("m"+key),"KUTU",""))).anyMatch(e->e.contains("paket adedini de girin"));
        assertThat(errorsOf(withUnit(create("n"+key),"PAKET","0"))).anyMatch(e->e.contains("sıfırdan büyük"));
        assertThat(errorsOf(withUnit(create("o"+key),"LITRE","2"))).anyMatch(e->e.contains("LITRE biriminde paket adedi 1 olmalı"));
    }
    @Test void oneBarcodeCannotStandForTwoPackageContentsInAnImport(){
        String barcode="99"+key.replace("-","").substring(0,10);
        catalog.create(staff,new AdminCatalogService.ProductInput("Barkod sahibi "+key,"owner-"+key,"Test","Workflow","workflow","OWN-"+key,barcode,BigDecimal.TEN,BigDecimal.ONE,BigDecimal.TEN,true));
        var row=withUnit(new AdminCatalogImportService.Row("BARC-"+key,barcode,"1","1","20","Barkodlu","barc-"+key,"workflow","Workflow",""),"KUTU","12");
        assertThat(errorsOf(row)).anyMatch(e->e.contains("farklı birim veya paket adediyle"));
        // The previous 10-column shape still means "unit blank" and is rejected by the existing duplicate-barcode rule.
        assertThat(errorsOf(new AdminCatalogImportService.Row("BARC2-"+key,barcode,"1","1","20","Barkodlu","barc2-"+key,"workflow","Workflow",""))).isNotEmpty();
    }
    AdminWorkQueueController.Queue queueFor(String role) {
        var principal=new StaffPrincipal(staff,"test",Set.of(role));
        var context=org.springframework.security.core.context.SecurityContextHolder.getContext();
        context.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(principal,null,List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_"+role))));
        try{return queue.queue(principal);}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    }
    @Test void dailyQueueIsRoleScopedAndAnonymousIsRejected() throws Exception {
        var content=queueFor("CONTENT");
        assertThat(content.groups()).extracting(AdminWorkQueueController.Group::key).containsExactly("photos","prices");
        assertThat(content.groups().getFirst().count()).isGreaterThanOrEqualTo(1);
        assertThat(queueFor("WAREHOUSE").groups()).extracting(AdminWorkQueueController.Group::key).containsExactly("stock");
        assertThat(queueFor("SUPPORT").groups()).extracting(AdminWorkQueueController.Group::key).containsExactly("shipping","returns");
        mvc.perform(get("/api/v1/admin/work-queue")).andExpect(status().isUnauthorized());
    }
}
