package com.harf29.commerce.editorial;

import com.harf29.commerce.catalog.admin.CatalogMediaService;
import com.harf29.commerce.catalog.PublicCatalogRepository;
import com.harf29.commerce.marketing.CollectionVisibility;
import com.harf29.commerce.staff.StaffAuditRepository;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class EditorialService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final StaffAuditRepository audit;
    private final CatalogMediaService media;
    private final PublicCatalogRepository catalog;
    private final CollectionVisibility collections;
    public EditorialService(JdbcTemplate jdbc, ObjectMapper json, StaffAuditRepository audit, CatalogMediaService media,
                            PublicCatalogRepository catalog, CollectionVisibility collections) {
        this.jdbc = jdbc; this.json = json; this.audit = audit; this.media = media;
        this.catalog = catalog; this.collections = collections;
    }
    public record Image(Long assetId, String alt, int x, int y) {}
    public record Hero(String title, String text, String label, String href, Image image) {}
    public record Category(String slug, Image image) {}
    public record Story(String title, String text, String href, Image image) {}
    public record Document(Hero hero, List<Category> categories, List<String> sections, List<Story> stories) {}
    public record State(long version, Document draft, Document published, OffsetDateTime publishedAt) {}
    public record Save(long version, Document draft) {}
    public record Version(long version) {}
    public record Asset(long id, int width, int height, long byteSize) {}

    public State state() { return state(false); }
    private State state(boolean lock) {
        return jdbc.query("select version, draft::text, published::text, published_at from storefront_editorial where id = 1" + (lock ? " for update" : ""),
            (rs,n) -> new State(rs.getLong(1), parse(rs.getString(2)), parse(rs.getString(3)), rs.getObject(4, OffsetDateTime.class))).getFirst();
    }
    public Document published() { return state().published(); }
    private Document parse(String value) { return value == null ? null : json.readValue(value, Document.class); }
    @Transactional
    public State save(long staffId, Save input) {
        if (input == null) throw bad("Taslak zorunludur.");
        checkVersion(state(true), input.version());
        validate(input.draft());
        jdbc.update("update storefront_editorial set draft = ?::jsonb, version = version + 1, updated_at = now() where id = 1", json.writeValueAsString(input.draft()));
        audit.record(staffId, "EDITORIAL_SAVE", "STOREFRONT", "1", Map.of("version", input.version()+1));
        return state();
    }
    @Transactional
    public State publish(long staffId, Version input) {
        State current = state(true);
        if (input == null) throw bad("Sürüm zorunludur.");
        checkVersion(current, input.version()); validate(current.draft());
        jdbc.update("update storefront_editorial set published = draft, published_at = now(), version = version + 1, updated_at = now() where id = 1");
        audit.record(staffId, "EDITORIAL_PUBLISH", "STOREFRONT", "1", Map.of("version", input.version()+1));
        return state();
    }
    private void checkVersion(State state, long version) {
        if (state.version() != version) throw new ResponseStatusException(HttpStatus.CONFLICT, "Vitrin başka bir personel tarafından değiştirildi. Sayfayı yenileyin; değişiklikleriniz kaydedilmedi.");
    }
    private void validate(Document d) {
        if (d == null || d.hero() == null || d.categories() == null || d.sections() == null || d.stories() == null) throw bad("Vitrin alanları eksik.");
        text(d.hero().title(), 100, true); text(d.hero().text(), 300, false); text(d.hero().label(), 60, true); href(d.hero().href()); image(d.hero().image());
        Set<String> allowed = Set.of("hero", "categories", "featured", "stories", "daily");
        if (d.sections().size() != 5 || !new HashSet<>(d.sections()).equals(allowed)) throw bad("Ana sayfanın beş bölümü birer kez sıralanmalı.");
        if (d.categories().size() > 100 || d.stories().size() > 4) throw bad("En fazla 100 kategori ve 4 tanıtım kartı düzenlenebilir.");
        Set<String> slugs = new HashSet<>();
        for (Category c : d.categories()) {
            if (c == null || c.slug() == null || !slugs.add(c.slug())) throw bad("Kategori tekrarlanamaz.");
            if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from catalog_categories where slug = ? and is_active)", Boolean.class, c.slug()))) throw bad("Kategori bulunamadı.");
            image(c.image());
        }
        for (Story s : d.stories()) {
            if (s == null) throw bad("Tanıtım kartı eksik.");
            text(s.title(), 100, true); text(s.text(), 240, false); href(s.href()); image(s.image());
            if (s.image().assetId() == null) throw bad("Tanıtım kartına görsel yükleyin.");
        }
    }
    private void image(Image image) {
        if (image == null || image.x()<0 || image.x()>100 || image.y()<0 || image.y()>100) throw bad("Görsel odak noktası 0–100 arasında olmalı.");
        text(image.alt(), 300, image.assetId()!=null);
        if (image.assetId()!=null && !Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from storefront_editorial_assets where id = ?)", Boolean.class,image.assetId()))) throw bad("Görsel bulunamadı.");
    }
    private void href(String value) {
        // Only actual storefront routes; no external redirects, scripts, encoded slashes or arbitrary HTML.
        if (value == null || value.length()>240 || !value.matches("(?:/|/#category-title|/arama|/firsatlar|/firsatlar\\?donem=yakinda|/(?:kategori|urun|firsatlar)/[a-z0-9]+(?:-[a-z0-9]+)*)")) throw bad("Mağaza içindeki geçerli bir sayfa bağlantısını kullanın.");
        // Read authoritative visibility, bypassing the public cache. validate() runs on save and publish.
        boolean visible = value.startsWith("/kategori/") ? catalog.category(value.substring(10)).isPresent()
            : value.startsWith("/urun/") ? catalog.findBySlug(value.substring(6)).isPresent()
            : !value.startsWith("/firsatlar/") || collections.isVisible(value.substring(11));
        if (!visible) throw bad("Bağlantı hedefi mağazada erişilebilir değil: " + value
            + ". Yayındaki bir ürün, kategori veya koleksiyon seçin.");
    }
    private void text(String value, int max, boolean required) {
        if (value==null || value.length()>max || (required && value.isBlank()) || value.chars().anyMatch(c -> c<32 && c!='\n')) throw bad("Metin boş, çok uzun veya geçersiz karakter içeriyor.");
    }
    @Transactional
    public Asset upload(long staffId, MultipartFile file) {
        CatalogMediaService.Processed p = media.optimizeImage(file);
        Long id = jdbc.queryForObject("insert into storefront_editorial_assets(content,content_type,byte_size,width,height) values (?,?,?,?,?) returning id",Long.class,p.bytes(),p.contentType(),p.bytes().length,p.width(),p.height());
        audit.record(staffId,"EDITORIAL_IMAGE_UPLOAD","STOREFRONT_ASSET",String.valueOf(id),Map.of("bytes",p.bytes().length));
        return new Asset(id,p.width(),p.height(),p.bytes().length);
    }
    public CatalogMediaService.StoredMedia read(long id, boolean admin) {
        if (!admin && !references(published(), id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return jdbc.query("select content_type, content, byte_size from storefront_editorial_assets where id = ?",(rs,n)->new CatalogMediaService.StoredMedia(rs.getString(1),rs.getBytes(2),rs.getLong(3)),id).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private boolean references(Document d, long id) {
        return d!=null && (Objects.equals(d.hero().image().assetId(),id) || d.categories().stream().anyMatch(c->Objects.equals(c.image().assetId(),id)) || d.stories().stream().anyMatch(s->Objects.equals(s.image().assetId(),id)));
    }
    private static ResponseStatusException bad(String text) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,text); }
}
