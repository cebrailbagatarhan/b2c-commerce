package com.harf29.commerce.editorial;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.harf29.commerce.catalog.admin.CatalogMediaService;
import com.harf29.commerce.account.AccountCsrfFilter;
import jakarta.servlet.http.Cookie;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest @AutoConfigureMockMvc @Testcontainers
class EditorialMediaIntegrationTests {
    @Container @ServiceConnection static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:18.6-alpine");
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("staff.bootstrap-email",()->"editor@example.test");r.add("staff.bootstrap-password",()->"Editorial-Test-1234");
        r.add("staff.session-cookie-name",()->"29harf_staff");r.add("staff.cookie-secure",()->"false");
    }
    @Autowired EditorialService editorial; @Autowired CatalogMediaService media; @Autowired JdbcTemplate jdbc; @Autowired ObjectMapper json; @Autowired MockMvc mvc;
    @Autowired com.harf29.commerce.staff.StaffService staffService;
    long staff;
    @BeforeEach void reset(){staff=jdbc.queryForObject("select id from staff_accounts where normalized_email='editor@example.test'",Long.class);
        jdbc.update("update storefront_editorial set version=0,draft=?::jsonb,published=null,published_at=null where id=1",json.writeValueAsString(document(null)));
        jdbc.update("insert into catalog_categories(slug,name,is_active) values ('editorial-test','Kategori',true) on conflict(slug) do update set is_active=true");}
    EditorialService.Document document(Long asset){
        var image=new EditorialService.Image(asset,asset==null?"":"Doğal ürün fotoğrafı",35,60);
        return new EditorialService.Document(new EditorialService.Hero("Yeni vitrin","Açıklama","Keşfet","/arama",image),List.of(),List.of("hero","categories","featured","stories","daily"),List.of());
    }
    MockMultipartFile photo() throws Exception {var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(40,30,BufferedImage.TYPE_INT_RGB),"png",bytes);return new MockMultipartFile("file","urun.png","image/png",bytes.toByteArray());}
    long product(String sku,String barcode){
        String key=UUID.randomUUID().toString();long id=jdbc.queryForObject("insert into catalog_products(erp_product_id,slug,name,source_revision) values (?,?,'Fotoğraf ürünü',1) returning id",Long.class,key,key);
        jdbc.update("insert into catalog_skus(product_id,erp_sku_id,sku_code,variant_key,barcode,unit,currency,vat_rate,public_price,stock_quantity,is_active,source_revision) values (?,?,?,'default',?,'AD','TRY',20,10,2,true,1)",id,key,sku,barcode);return id;
    }
    @Test void draftAssetsStayPrivateUntilVersionedPublishAndRepublish() throws Exception {
        var asset=editorial.upload(staff,photo());
        var saved=editorial.save(staff,new EditorialService.Save(0,document(asset.id())));
        assertThat(saved.version()).isEqualTo(1);assertThat(editorial.published()).isNull();
        mvc.perform(get("/api/v1/catalog/editorial/assets/"+asset.id())).andExpect(status().isNotFound());
        editorial.publish(staff,new EditorialService.Version(1));
        assertThat(editorial.published().hero().image().assetId()).isEqualTo(asset.id());
        mvc.perform(get("/api/v1/catalog/editorial/assets/"+asset.id())).andExpect(status().isOk());
        assertThatThrownBy(()->editorial.save(staff,new EditorialService.Save(1,document(null)))).isInstanceOf(ResponseStatusException.class);
        editorial.save(staff,new EditorialService.Save(2,document(null)));
        assertThat(editorial.published().hero().image().assetId()).isEqualTo(asset.id());
        editorial.publish(staff,new EditorialService.Version(3));
        mvc.perform(get("/api/v1/catalog/editorial/assets/"+asset.id())).andExpect(status().isNotFound());
    }
    @Test void invalidLinksDuplicateSectionsAndMissingCategoryDoNotChangeDraft(){
        var d=document(null);
        for(String href:List.of("javascript:alert(1)","//evil.example","https://evil.example","/%2f%2fevil","/admin")){
            var bad=new EditorialService.Document(new EditorialService.Hero("Başlık","Metin","Git",href,d.hero().image()),d.categories(),d.sections(),d.stories());
            assertThatThrownBy(()->editorial.save(staff,new EditorialService.Save(0,bad))).isInstanceOf(ResponseStatusException.class);
        }
        assertThatThrownBy(()->editorial.save(staff,new EditorialService.Save(0,new EditorialService.Document(d.hero(),d.categories(),List.of("hero","hero"),d.stories())))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->editorial.save(staff,new EditorialService.Save(0,new EditorialService.Document(d.hero(),List.of(new EditorialService.Category("does-not-exist",d.hero().image())),d.sections(),d.stories())))).isInstanceOf(ResponseStatusException.class);
        assertThat(editorial.state().version()).isZero();
    }
    EditorialService.Document linkedDocument(String href) {
        var d=document(null);
        return new EditorialService.Document(new EditorialService.Hero("Başlık","Metin","Git",href,d.hero().image()),
            d.categories(),d.sections(),d.stories());
    }
    void rejectedLink(String href) {
        var before=editorial.state();
        assertThatThrownBy(()->editorial.save(staff,new EditorialService.Save(before.version(),linkedDocument(href))))
            .isInstanceOfSatisfying(ResponseStatusException.class,error->{
                assertThat(error.getStatusCode().value()).isEqualTo(400);
                assertThat(error.getReason()).contains(href);
            });
        assertThat(editorial.state()).isEqualTo(before);
    }
    void acceptedLink(String href) {
        long version=editorial.state().version();
        editorial.save(staff,new EditorialService.Save(version,linkedDocument(href)));
        editorial.publish(staff,new EditorialService.Version(version+1));
        assertThat(editorial.published().hero().href()).isEqualTo(href);
    }
    @Test void productLinksFollowPublicVisibilityWithoutRequiringStock() {
        long id=product("LINK-"+UUID.randomUUID(),null);
        String href="/urun/"+jdbc.queryForObject("select slug from catalog_products where id=?",String.class,id);
        rejectedLink("/urun/missing-"+UUID.randomUUID());
        rejectedLink(href); // Draft, inactive product.
        jdbc.update("update catalog_products set is_active=true,publication_status='PUBLISHED',published_at=now()+interval '1 day' where id=?",id);
        rejectedLink(href);
        jdbc.update("update catalog_products set published_at=now()-interval '1 day' where id=?",id);
        jdbc.update("update catalog_skus set is_active=false where product_id=?",id);
        rejectedLink(href);
        jdbc.update("update catalog_skus set is_active=true,public_price=null where product_id=?",id);
        rejectedLink(href);
        jdbc.update("update catalog_skus set public_price=0,stock_quantity=0 where product_id=?",id);
        acceptedLink(href); // A visible out-of-stock or zero-priced detail page is still a valid link.
        jdbc.update("update catalog_products set is_active=false where id=?",id);
        rejectedLink(href);
        jdbc.update("update catalog_products set is_active=true,publication_status='ARCHIVED' where id=?",id);
        rejectedLink(href);
    }
    @Test void categoryLinksRequireAPublicCategoryAndStaticRoutesRemainValid() {
        for(String href:List.of("/","/#category-title","/arama","/firsatlar","/firsatlar?donem=yakinda")) acceptedLink(href);
        String slug="link-category-"+UUID.randomUUID(),href="/kategori/"+slug;
        rejectedLink(href);
        long category=jdbc.queryForObject("insert into catalog_categories(slug,name,is_active) values (?,'Link kategorisi',true) returning id",Long.class,slug);
        rejectedLink(href); // An empty category is absent from the public API.
        long id=product("CATEGORY-LINK-"+UUID.randomUUID(),null);
        jdbc.update("insert into catalog_product_categories(product_id,category_id,is_primary) values (?,?,true)",id,category);
        rejectedLink(href);
        jdbc.update("update catalog_products set is_active=true,publication_status='PUBLISHED',published_at=now()-interval '1 day' where id=?",id);
        acceptedLink(href);
        jdbc.update("update catalog_categories set is_active=false where id=?",category);
        rejectedLink(href);
    }
    @Test void collectionLinksUseTheSameWindowAndCouponRulesAsThePublicRoute() throws Exception {
        String slug="link-collection-"+UUID.randomUUID(),href="/firsatlar/"+slug;
        rejectedLink(href);
        long campaign=jdbc.queryForObject("""
            insert into marketing_campaigns(name,slug,status,target_scope,starts_at,ends_at)
            values ('Koleksiyon',?,'DRAFT','ALL',now()-interval '1 day',now()+interval '15 days') returning id
            """,Long.class,slug);
        rejectedLink(href);
        jdbc.update("update marketing_campaigns set status='ACTIVE' where id=?",campaign);
        acceptedLink(href);
        jdbc.update("update marketing_campaigns set starts_at=now()+interval '2 days' where id=?",campaign);
        acceptedLink(href); // Upcoming collections within seven days are already readable.
        mvc.perform(get("/api/v1/marketing/collections/"+slug)).andExpect(status().isOk());
        jdbc.update("update marketing_campaigns set starts_at=now()+interval '8 days' where id=?",campaign);
        rejectedLink(href);
        mvc.perform(get("/api/v1/marketing/collections/"+slug)).andExpect(status().isNotFound());
        jdbc.update("update marketing_campaigns set starts_at=now()-interval '2 days',ends_at=now()-interval '1 day' where id=?",campaign);
        rejectedLink(href);
        jdbc.update("update marketing_campaigns set ends_at=now()+interval '2 days' where id=?",campaign);
        for(String status:List.of("PAUSED","ENDED","DRAFT")) {
            jdbc.update("update marketing_campaigns set status=? where id=?",status,campaign);
            rejectedLink(href);
        }
        jdbc.update("update marketing_campaigns set status='ACTIVE' where id=?",campaign);
        long coupon=jdbc.queryForObject("""
            insert into pricing_coupons(code,discount_type,discount_value,starts_at,ends_at,max_uses,used_count,is_active)
            values (?,'FIXED',1,now()-interval '2 days',now()+interval '1 day',1,0,false) returning id
            """,Long.class,"LINK-"+UUID.randomUUID());
        jdbc.update("update marketing_campaigns set coupon_id=? where id=?",coupon,campaign);
        rejectedLink(href);
        jdbc.update("update pricing_coupons set is_active=true,used_count=1 where id=?",coupon);
        rejectedLink(href);
        jdbc.update("update pricing_coupons set used_count=0,ends_at=now()-interval '1 day' where id=?",coupon);
        rejectedLink(href);
        jdbc.update("update pricing_coupons set ends_at=now()+interval '1 day' where id=?",coupon);
        acceptedLink(href);
    }
    @Test void publishRechecksSavedLinksAndKeepsPreviousPublicationOnFailure() {
        acceptedLink("/arama");
        long id=product("REPUBLISH-LINK-"+UUID.randomUUID(),null);
        jdbc.update("update catalog_products set is_active=true,publication_status='PUBLISHED',published_at=now()-interval '1 day' where id=?",id);
        String href="/urun/"+jdbc.queryForObject("select slug from catalog_products where id=?",String.class,id);
        editorial.save(staff,new EditorialService.Save(editorial.state().version(),linkedDocument(href)));
        var before=editorial.state();
        jdbc.update("update catalog_products set is_active=false where id=?",id);
        assertThatThrownBy(()->editorial.publish(staff,new EditorialService.Version(before.version())))
            .isInstanceOfSatisfying(ResponseStatusException.class,error->assertThat(error.getStatusCode().value()).isEqualTo(400));
        assertThat(editorial.state()).isEqualTo(before);
        assertThat(editorial.published().hero().href()).isEqualTo("/arama");
        jdbc.update("update catalog_products set is_active=true where id=?",id);
        editorial.publish(staff,new EditorialService.Version(before.version()));
        assertThat(editorial.published().hero().href()).isEqualTo(href);
    }
    @Test void storyLinksAreCheckedAndHttpRejectionPreservesDraft() throws Exception {
        var d=document(null);var asset=editorial.upload(staff,photo());
        var story=new EditorialService.Story("Tanıtım","Metin","/urun/missing-story",new EditorialService.Image(asset.id(),"Görsel",50,50));
        assertThatThrownBy(()->editorial.save(staff,new EditorialService.Save(0,
            new EditorialService.Document(d.hero(),d.categories(),d.sections(),List.of(story)))))
            .isInstanceOfSatisfying(ResponseStatusException.class,error->assertThat(error.getReason()).contains(story.href()));
        String token="editorial-link-csrf-123456789";
        Cookie session=new Cookie("29harf_staff",staffService.login("editor@example.test","Editorial-Test-1234","link-test").sessionToken());
        mvc.perform(put("/api/v1/admin/editorial").cookie(session,new Cookie(AccountCsrfFilter.COOKIE_NAME,token))
            .header(AccountCsrfFilter.HEADER_NAME,token).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new EditorialService.Save(0,linkedDocument("/urun/missing-http")))))
            .andExpect(status().isBadRequest());
        assertThat(editorial.state().version()).isZero();
        assertThat(editorial.state().draft()).isEqualTo(d);
        assertThat(editorial.published()).isNull();
    }
    @Test void appendRetriesAreIdempotentFullSlotsDoNotOverwriteAndReorderIsAtomic() throws Exception {
        long p=product("PHOTO-"+UUID.randomUUID(),"00000000129");UUID key=UUID.randomUUID();
        var a=media.append(staff,p,photo(),key,"İlk");assertThat(media.append(staff,p,photo(),key,"İlk").id()).isEqualTo(a.id());
        var b=media.append(staff,p,photo(),UUID.randomUUID(),"İkinci");var c=media.append(staff,p,photo(),UUID.randomUUID(),"Üçüncü");
        assertThatThrownBy(()->media.append(staff,p,photo(),UUID.randomUUID(),"Dördüncü")).isInstanceOf(ResponseStatusException.class);
        var reordered=media.reorder(staff,p,new CatalogMediaService.Reorder(List.of(a.id(),b.id(),c.id()),List.of(c.id(),a.id(),b.id())));
        assertThat(reordered.getFirst().id()).isEqualTo(c.id());
        assertThat(jdbc.queryForObject("select storage_key from catalog_product_images where product_id=? and sort_order=0",String.class,p)).isEqualTo("db-media:"+c.id());
        assertThatThrownBy(()->media.reorder(staff,p,new CatalogMediaService.Reorder(List.of(a.id(),b.id(),c.id()),List.of(a.id(),c.id(),b.id())))).isInstanceOf(ResponseStatusException.class);
        assertThat(media.list(p)).hasSize(3);
    }
    @Test void exactCodesKeepZerosAndAmbiguousBarcodesReturnAllCandidates() {
        String barcode="000"+System.nanoTime();long a=product("MATCH-A-"+UUID.randomUUID(),barcode);long b=product("MATCH-B-"+UUID.randomUUID(),barcode);
        assertThat(media.match(barcode,"BARCODE").stream().map(CatalogMediaService.Match::productId)).containsExactly(a,b);
        assertThat(media.match(barcode.substring(3),"BARCODE")).isEmpty();assertThat(media.match("%","SKU")).isEmpty();
    }
    @Test void invalidImageDoesNotCreateAssetOrReplaceProduct() throws Exception {
        long p=product("INVALID-"+UUID.randomUUID(),null);var bad=new MockMultipartFile("file","fake.png","image/png","not an image".getBytes());
        assertThatThrownBy(()->media.append(staff,p,bad,UUID.randomUUID(),"Test")).isInstanceOf(ResponseStatusException.class);
        assertThat(media.list(p)).isEmpty();assertThatThrownBy(()->editorial.upload(staff,bad)).isInstanceOf(ResponseStatusException.class);
    }
    @Test void authenticatedWriteRequiresCsrfAndPersistsThroughHttp() throws Exception {
        String token="editorial-test-csrf-123456789";Cookie csrf=new Cookie(AccountCsrfFilter.COOKIE_NAME,token);
        var login=mvc.perform(post("/api/v1/admin/auth/login").cookie(csrf).header(AccountCsrfFilter.HEADER_NAME,token).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"editor@example.test\",\"password\":\"Editorial-Test-1234\"}")).andExpect(status().isOk()).andReturn();
        String header=login.getResponse().getHeader("Set-Cookie");String cookie=header.substring(header.indexOf("29harf_staff=")+13).split(";")[0];
        Cookie session=new Cookie("29harf_staff",cookie);
        mvc.perform(put("/api/v1/admin/editorial").cookie(session).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(new EditorialService.Save(0,document(null))))).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/admin/editorial").cookie(session,csrf).header(AccountCsrfFilter.HEADER_NAME,token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(new EditorialService.Save(0,document(null))))).andExpect(status().isOk());
        assertThat(editorial.state().version()).isEqualTo(1);
    }
    @Test void unsupportedRoleCannotReadDraftOrMatchProducts() throws Exception {
        // Exercise the real cookie/session filter, not a mock security context.
        String email="support-"+UUID.randomUUID()+"@example.test";
        long support=jdbc.queryForObject("insert into staff_accounts(email,normalized_email,password_hash,status) select ?,?,password_hash,'ACTIVE' from staff_accounts where id=? returning id",Long.class,email,email,staff);
        jdbc.update("insert into staff_account_roles(staff_account_id,role) values (?,'SUPPORT')",support);
        Cookie session=new Cookie("29harf_staff",staffService.login(email,"Editorial-Test-1234","integration").sessionToken());
        mvc.perform(get("/api/v1/admin/editorial").cookie(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/editorial/assets/1").cookie(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/catalog/media-match?type=SKU&code=00129").cookie(session)).andExpect(status().isForbidden());
    }
    @Test void anonymousCannotReadDraftOrMatchProducts() throws Exception {
        mvc.perform(get("/api/v1/admin/editorial")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/catalog/media-match?type=SKU&code=00129")).andExpect(status().isUnauthorized());
    }
}
