package com.harf29.commerce.preview;

import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(10)
@ConditionalOnProperty(prefix = "preview.catalog", name = "seed", havingValue = "true")
public class PreviewCatalogSeeder implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final boolean seedOnce;

    public PreviewCatalogSeeder(JdbcTemplate jdbc, @Value("${preview.catalog.seed-once:false}") boolean seedOnce) {
        this.jdbc = jdbc;
        this.seedOnce = seedOnce;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // Marker and seed commit together. Restarts must preserve local edits,
        // archived products and changed stock, even if the catalog is now empty.
        if (seedOnce && jdbc.update("""
            insert into platform_metadata(metadata_key, metadata_value)
            values ('local_preview_catalog_seed', 'preview-v3')
            on conflict (metadata_key) do nothing
            """) == 0) return;

        long electronics = category("elektronik", "Elektronik", 10);
        long home = category("ev-yasam", "Ev & Yaşam", 20);
        long stationery = category("kirtasiye", "Kırtasiye", 30);
        long care = category("kisisel-bakim", "Kişisel Bakım", 40);
        long kids = category("anne-cocuk", "Anne & Çocuk", 50);
        long sport = category("spor-outdoor", "Spor & Outdoor", 60);
        long computer = category("bilgisayar-aksesuar", "Bilgisayar & Aksesuar", 70);
        long mobile = category("telefon-aksesuar", "Telefon & Aksesuar", 80);
        long kitchen = category("mutfak", "Mutfak", 90);
        long office = category("ofis", "Ofis", 100);
        long travel = category("canta-seyahat", "Çanta & Seyahat", 110);
        long hobby = category("hobi-oyun", "Hobi & Oyun", 120);
        long books = category("kitap", "Kitap", 130);
        long pet = category("pet-shop", "Pet Shop", 140);

        long select = brand("29-harf-seckisi", "29 Harf Seçkisi", "PREVIEW-BRAND-SELECT");
        long homeBrand = brand("29-harf-home", "29 Harf Home", "PREVIEW-BRAND-HOME");
        long paper = brand("29-harf-paper", "29 Harf Paper", "PREVIEW-BRAND-PAPER");
        long careBrand = brand("29-harf-care", "29 Harf Care", "PREVIEW-BRAND-CARE");
        long kidsBrand = brand("29-harf-kids", "29 Harf Kids", "PREVIEW-BRAND-KIDS");
        long active = brand("29-harf-active", "29 Harf Active", "PREVIEW-BRAND-ACTIVE");
        long tech = brand("29-harf-tech", "29 Harf Tech", "PREVIEW-BRAND-TECH");
        long mobileBrand = brand("29-harf-mobile", "29 Harf Mobile", "PREVIEW-BRAND-MOBILE");
        long kitchenBrand = brand("29-harf-kitchen", "29 Harf Kitchen", "PREVIEW-BRAND-KITCHEN");
        long officeBrand = brand("29-harf-office", "29 Harf Office", "PREVIEW-BRAND-OFFICE");
        long travelBrand = brand("29-harf-travel", "29 Harf Travel", "PREVIEW-BRAND-TRAVEL");
        long hobbyBrand = brand("29-harf-hobby", "29 Harf Hobby", "PREVIEW-BRAND-HOBBY");
        long bookBrand = brand("29-harf-books", "29 Harf Books", "PREVIEW-BRAND-BOOKS");
        long petBrand = brand("29-harf-pet", "29 Harf Pet", "PREVIEW-BRAND-PET");

        product(select, electronics, "ELEC-01", "studio-kablosuz-kulaklik", "Studio Kablosuz Kulaklık",
            "Günlük kullanım için sade tasarımlı önizleme kulaklık.", "2499.90", "9");
        product(select, electronics, "ELEC-02", "compact-tr-klavye", "Compact TR Klavye",
            "Masaüstü çalışma alanları için kompakt önizleme klavye.", "1399.00", "14");

        product(homeBrand, home, "HOME-01", "moduler-masaustu-duzenleyici", "Modüler Masaüstü Düzenleyici",
            "Çalışma alanını düzenlemek için modüler önizleme ürünü.", "649.90", "18");
        product(homeBrand, home, "HOME-02", "soft-light-masa-lambasi", "Soft Light Masa Lambası",
            "Okuma ve çalışma masası için sıcak ışıklı önizleme lamba.", "899.90", "11");

        product(paper, stationery, "PAPER-01", "daily-grid-defter", "Daily Grid Spiralli Defter",
            "Notlar ve günlük planlama için kareli önizleme defter.", "189.90", "32");
        product(paper, stationery, "PAPER-02", "soft-tip-marker-seti", "Soft Tip 6'lı Marker Seti",
            "Çalışma ve planlama için yumuşak tonlu önizleme marker seti.", "149.90", "27");

        product(careBrand, care, "CARE-01", "compact-sac-kurutma-makinesi", "Compact Saç Kurutma Makinesi",
            "Ev ve seyahat kullanımı için kompakt önizleme cihaz.", "1099.90", "7");
        product(careBrand, care, "CARE-02", "daily-care-set", "Daily Care 3'lü Bakım Seti",
            "Günlük kişisel bakım rutini için önizleme set.", "459.90", "16");

        product(kidsBrand, kids, "KIDS-01", "mini-school-sirt-cantasi", "Mini School Sırt Çantası",
            "Günlük okul kullanımı için hafif önizleme sırt çantası.", "799.90", "13");
        product(kidsBrand, kids, "KIDS-02", "renkli-yapi-bloklari", "Renkli Yapı Blokları",
            "Serbest oyun için büyük parçalı önizleme blok seti.", "529.90", "19");

        product(active, sport, "SPORT-01", "active-steel-matara", "Active Steel Matara",
            "Günlük kullanım ve spor için çelik önizleme matara.", "699.90", "22");
        product(active, sport, "SPORT-02", "comfort-yoga-mati", "Comfort Yoga Matı",
            "Ev egzersizi için kaymaz yüzeyli önizleme mat.", "849.90", "10");

        product(tech, computer, "TECH-01", "usb-c-6si-1-arada-hub", "USB-C 6'sı 1 Arada Hub",
            "Notebook ve masaüstü kullanım için çoklu bağlantı önizleme hub.", "1199.90", "12");
        product(tech, computer, "TECH-02", "silent-click-kablosuz-mouse", "Silent Click Kablosuz Mouse",
            "Sessiz tıklama ve günlük çalışma için kompakt önizleme mouse.", "749.90", "21");

        product(mobileBrand, mobile, "MOBILE-01", "20w-usb-c-hizli-sarj-adaptoru", "20W USB-C Hızlı Şarj Adaptörü",
            "Telefon ve aksesuarlar için kompakt önizleme şarj adaptörü.", "699.90", "24");
        product(mobileBrand, mobile, "MOBILE-02", "compact-10000mah-powerbank", "Compact 10.000 mAh Powerbank",
            "Günlük taşınabilir enerji ihtiyacı için önizleme powerbank.", "1199.90", "15");

        product(kitchenBrand, kitchen, "KITCHEN-01", "daily-steel-termos-500ml", "Daily Steel Termos 500 ml",
            "Sıcak ve soğuk içecekler için çelik önizleme termos.", "849.90", "18");
        product(kitchenBrand, kitchen, "KITCHEN-02", "4lu-saklama-kabi-seti", "4'lü Saklama Kabı Seti",
            "Mutfak düzeni için kapaklı önizleme saklama seti.", "399.90", "26");

        product(officeBrand, office, "OFFICE-01", "soft-desk-masa-pedi", "Soft Desk Masa Pedi",
            "Çalışma alanını korumak ve düzenlemek için önizleme masa pedi.", "549.90", "20");
        product(officeBrand, office, "OFFICE-02", "a4-evrak-duzenleyici", "A4 Evrak Düzenleyici",
            "Dosya ve belgeler için katmanlı önizleme evrak düzenleyici.", "289.90", "30");

        product(travelBrand, travel, "TRAVEL-01", "cabin-organizer-seti", "Cabin Organizer Seti",
            "Bavul içi düzen için çok parçalı önizleme organizer seti.", "459.90", "17");
        product(travelBrand, travel, "TRAVEL-02", "city-tote-gunluk-canta", "City Tote Günlük Çanta",
            "Günlük taşıma için sade tasarımlı önizleme tote çanta.", "899.90", "10");

        product(hobbyBrand, hobby, "HOBBY-01", "1000-parca-sehir-puzzle", "1000 Parça Şehir Puzzle",
            "Evde keyifli zaman için 1000 parçalık önizleme puzzle.", "429.90", "18");
        product(hobbyBrand, hobby, "HOBBY-02", "12-renk-akrilik-boya-seti", "12 Renk Akrilik Boya Seti",
            "Hobi çalışmaları için temel renklerden oluşan önizleme boya seti.", "329.90", "22");

        product(bookBrand, books, "BOOK-01", "gunluk-planlama-rehberi", "Günlük Planlama Rehberi",
            "Günlük planlama ve odaklanma için hazırlanmış önizleme kitap.", "219.90", "25");
        product(bookBrand, books, "BOOK-02", "cocuk-hikaye-seckisi-5-kitap", "Çocuk Hikaye Seçkisi 5 Kitap",
            "Çocuklar için beş kitaptan oluşan önizleme hikaye seti.", "349.90", "16");

        product(petBrand, pet, "PET-01", "kaymaz-taban-mama-kabi", "Kaymaz Taban Mama Kabı",
            "Evcil hayvanların günlük kullanımı için önizleme mama kabı.", "279.90", "14");
        product(petBrand, pet, "PET-02", "dayanikli-halat-oyuncak", "Dayanıklı Halat Oyuncak",
            "Aktif oyun için düğümlü önizleme halat oyuncak.", "199.90", "19");
    }

    private long brand(String slug, String name, String externalId) {
        return id("""
            insert into catalog_brands(slug, name, erp_external_id)
            values (?, ?, ?)
            on conflict (erp_external_id) do update
            set slug = excluded.slug, name = excluded.name
            returning id
            """, slug, name, externalId);
    }

    private long category(String slug, String name, int sort) {
        return id("""
            insert into catalog_categories(slug, name, sort_order, is_active)
            values (?, ?, ?, true)
            on conflict (slug) do update
            set name = excluded.name, sort_order = excluded.sort_order, is_active = true
            returning id
            """, slug, name, sort);
    }

    private void product(
        long brandId,
        long categoryId,
        String code,
        String slug,
        String name,
        String description,
        String price,
        String stock
    ) {
        String erpProductId = "PREVIEW-P-" + code;
        String erpSkuId = "PREVIEW-SKU-" + code;
        String skuCode = "PV-" + code;

        long productId = id("""
            insert into catalog_products(
                erp_product_id, slug, brand_id, name, description, is_active,
                publication_status, published_at, source_revision, external_version
            )
            values (?, ?, ?, ?, ?, true, 'PUBLISHED', now() - interval '1 minute', 1, 'preview-v3')
            on conflict (erp_product_id) do update
            set slug = excluded.slug,
                brand_id = excluded.brand_id,
                name = excluded.name,
                description = excluded.description,
                is_active = true,
                publication_status = 'PUBLISHED',
                published_at = coalesce(catalog_products.published_at, now() - interval '1 minute'),
                external_version = 'preview-v3',
                updated_at = now()
            returning id
            """,
            erpProductId, slug, brandId, name, description
        );

        jdbc.update("""
            update catalog_product_categories
            set is_primary = false
            where product_id = ?
            """, productId);
        jdbc.update("""
            insert into catalog_product_categories(product_id, category_id, sort_order, is_primary)
            values (?, ?, 0, true)
            on conflict (product_id, category_id) do update
            set sort_order = 0, is_primary = true
            """, productId, categoryId);

        jdbc.update("""
            insert into catalog_skus(
                product_id, erp_sku_id, sku_code, variant_key, barcode, unit,
                currency, vat_rate, public_price, stock_quantity, is_active,
                source_revision, external_version
            )
            values (?, ?, ?, 'default', null, 'AD', 'TRY', 20.00, ?, ?, true, 1, 'preview-v3')
            on conflict (erp_sku_id) do update
            set product_id = excluded.product_id,
                sku_code = excluded.sku_code,
                public_price = excluded.public_price,
                stock_quantity = excluded.stock_quantity,
                is_active = true,
                external_version = 'preview-v3',
                updated_at = now()
            """,
            productId, erpSkuId, skuCode, new BigDecimal(price), new BigDecimal(stock)
        );
    }

    private long id(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        if (value == null) throw new IllegalStateException("Preview seed did not return an id.");
        return value;
    }
}
