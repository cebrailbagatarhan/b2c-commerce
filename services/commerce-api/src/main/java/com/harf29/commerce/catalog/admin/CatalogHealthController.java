package com.harf29.commerce.catalog.admin;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only data-quality summary of the catalog. Counts are produced by the same
 * {@link AdminCatalogService#search} filters that power the product list, so a
 * drill-down link always shows exactly the counted products.
 *
 * <p>MISSING_REQUIRED_ATTRIBUTE (V41) counts products lacking an attribute that their category (or an
 * ancestor) marks as required; it stays 0 until a category defines requirements.
 */
@RestController
public class CatalogHealthController {
    public record Rule(
        String code, String title, String description, String severity,
        long count, String publication, String quality, String href
    ) {}

    public record Report(OffsetDateTime computedAt, long publishedProducts, long totalIssues, List<Rule> rules) {}

    private record RuleDef(String code, String title, String description, String severity) {}

    private static final List<RuleDef> RULES = List.of(
        new RuleDef("MISSING_IMAGE", "Fotoğrafı olmayan yayındaki ürünler", "Vitrinde görsel yok; dönüşümü düşürür.", "high"),
        new RuleDef("MISSING_PRICE", "Satış fiyatı eksik veya 0 olan yayındaki ürünler", "Aktif ve fiyatı 0'dan büyük bir varyant yok.", "high"),
        new RuleDef("NO_STOCK_ACTIVE", "Aktif ama tüm varyantlarda stok sıfır", "Yayında ve aktif; satılabilir stok yok.", "medium"),
        new RuleDef("MISSING_CATEGORY", "Kategorisi olmayan yayındaki ürünler", "Kategori ağacında ve filtrelerde görünmez.", "high"),
        new RuleDef("MISSING_DESCRIPTION", "Açıklaması olmayan yayındaki ürünler", "Ürün sayfası boş kalır; arama ve SEO zayıflar.", "medium"),
        new RuleDef("MISSING_BARCODE", "Barkodu eksik yayındaki ürünler", "En az bir varyantın barkodu yok.", "medium"),
        new RuleDef("DUPLICATE_BARCODE", "Barkodu başka SKU ile çakışan yayındaki ürünler", "Aynı barkod birden fazla SKU'da kullanılıyor.", "high"),
        new RuleDef("MISSING_REQUIRED_ATTRIBUTE", "Zorunlu kategori özelliği eksik yayındaki ürünler", "Kategorisinin zorunlu kıldığı bir özellik değeri girilmemiş; filtre ve karşılaştırma zayıflar.", "medium"),
        new RuleDef("LONG_NAME", "Çok uzun adlı yayındaki ürünler (>" + AdminCatalogService.LONG_NAME_THRESHOLD + " karakter)", "Liste ve arama sonuçlarında kesilir.", "low")
    );

    private final AdminCatalogService catalog;

    public CatalogHealthController(AdminCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/api/v1/admin/catalog-health")
    @PreAuthorize("hasAnyRole('ADMIN','MANAGEMENT','CONTENT')")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report() {
        long published = catalog.search("", "ALL", "PUBLISHED", "", "ALL", 0, 1).total();
        List<Rule> rules = new ArrayList<>();
        long issues = 0;
        for (RuleDef def : RULES) {
            long count = catalog.search("", "ALL", "PUBLISHED", "", def.code(), 0, 1).total();
            issues += count;
            rules.add(new Rule(def.code(), def.title(), def.description(), def.severity(), count,
                "PUBLISHED", def.code(), "/urunler?publication=PUBLISHED&quality=" + def.code()));
        }
        return new Report(OffsetDateTime.now(), published, issues, List.copyOf(rules));
    }
}
