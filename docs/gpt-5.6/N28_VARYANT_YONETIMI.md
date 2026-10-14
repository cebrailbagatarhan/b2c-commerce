# N28 — Mevcut varyantları yönet

2 Ekim 2026. N24 K1'in mevcut SKU kayıtlarına yönelik ilk teslimi. Kullanıcı yeni geliştirmeye izin verdi; açık talimat gelene kadar canlı deployment kapalı kalır.

## Kullanım

Ürünler sayfasında ürünü düzenle, **Tüm varyantları yönet** bağlantısını aç. Ayrı sayfada 200 kayıt sınırı olmadan sunucuda SKU/barkod/varyant anahtarı ara; aktif/pasif filtrele ve sayfala. Her sayfa 25 kayıttır, API en fazla 100 kabul eder. Sıralama kararlı SKU kimliğidir; kayıt değişimleri sırasında sayfalar arasında tek bir uzun snapshot tutulmaz.

İstenen satırı açıp manuel SKU, barkod, fiyat, fiziksel stok, KDV ve aktiflik bilgilerini kaydet. Boş fiyat public varyantı gizler; sıfır fiyat/stoğa izin verilir. Kodlar metindir, baştaki sıfırlar korunur; barkod resmi GTIN tahsisi değildir. Birim ve mevcut seçenek kombinasyonu salt okunur gösterilir. Yeni varyant/kombinasyon oluşturma ve birim değiştirme sonraki iştir.

Pasife alma SKU'yu silmez, yeni satışa kapatır. Geçmiş sipariş snapshot'ları, rezervasyon ve ödeme kayıtları değişmez; mevcut siparişleri otomatik iptal etmez. Netsis ürünündeki veya Netsis kaynaklı SKU'daki ticari alanlar API'de engellenir.

## Eşzamanlılık ve kaynak

V16 migration SKU'ya source_kind ve management_version ekler. Eski ADMIN ürünün yalnız ADMIN-SKU- dış kimliği taşıyan SKU'ları manuel olarak tanınır; belirsiz kayıtlar ERP kaynaklı kalır. Yeni manuel ürünün ilk SKU'su açıkça ADMIN yaratılır. Netsis projection writer güncellediği SKU'nun kaynağını ERP olarak işaretler. Eski ürün PATCH yolu da ilk SKU sahipliğini kontrol eder.

Her SKU UPDATE'i sürümü artırır; envanter tüketimi, eski ürün formu ve senkronizasyon buna dahildir. Yeni varyant PUT isteği ürün ve SKU kilidi altında hem sahiplik hem sürüm denetler. Eski form 409 alır; alanlar panelde kalır, kullanıcı güncel kaydı bilinçli olarak yükleyip yeniden düzenler. Duplicate SKU DB unique kısıtıyla korunur; SQL/veri hata yanıtına sızmaz. Bu teslim eski ürün PATCH API'sine zorunlu sürüm parametresi eklemez; o eski istemcilerin kendi aralarındaki son-yazan davranışı değişmez.

Güncelleme tek transaction'da SKU, ürün updated_at, audit ve arama outbox'ını yazar; public cache yalnız commit sonrası temizlenir. Renk/beden kombinasyonu ve ambalaj birimini serbest metinle değiştirmek bu teslimde kapalıdır.

## Doğrulama

Eklenen Java/PostgreSQL senaryoları: ikinci SKU'yu bağımsız düzenleme; sıfırlı barkod; 200 üstü sayfalama/literal arama; stale sürüm ve eşzamanlı iki edit; ürün ve SKU kaynak koruması; eski PATCH bypass reddi; duplicate SKU rollback; tutar sınırı/hassasiyet; rol/CSRF/ürün-SKU eşleşmesi; dolu V15 şemasından V16'ya veri koruyarak migration; tarihsel sipariş snapshot'ı korunması.

Panel: 320/1440 px arama, ikinci SKU, pasife alma, hata/güncel kayıt yükleme, Netsis salt okunurluğu; liste hatasından kurtarma ve yetkisiz sayfa erişimi. DB→API→mağaza: sentetik manuel ürün fiyat güncellemesi ve cache invalidation, baştaki sıfır ve pasife alınınca public API'den kaybolma.

Doğrulanan kod `3df206f701d84ac974e858b0766c1f6ba0c8ae2d`; [Platform CI 36968844601](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36968844601) altı işte başarılı. Java/PostgreSQL 90 test (0 hata/atlama), panel 47, mağaza 20 ve gerçek DB→API→mağaza 7 tarayıcı testi geçti. Typecheck/build, OpenAPI ve PostgreSQL kalıcılık/restore başarılı. 320/1440 px panel ekranları ve 390 px gerçek API mağaza ekranı incelendi; baştaki sıfırlar, fiyat yansıması ve çakışmada korunan düzenlemeler doğrulandı. İlk CI mobil uzun düğmede yatay taşma ve iki belirsiz test seçicisi yakaladı; CSS özgüllüğü ve seçiciler düzeltildi. Yirmi değişen dosyanın uzak Git blob SHA değeri yerel içerikle birebir doğrulandı. Son kanıt commit’i yalnız belgeleri değiştirir. Gerçek Netsis/ödeme/kargo veya production veritabanı kullanılmaz. Veri koruyan migration yalnız izole CI ortamında denenir, canlıya uygulanmaz.

## Sonraki kapsam

K1: özellik/option kimliklerine bağlı yeni varyant oluşturma, kombinasyon benzersizliği, birim/ambalaj politikası ve eski ürün düzenlemesinin sürümlü API'ye taşınması. Ardından K2 doğrulanabilir barkod etiketi ve K3 önizlemeli import. Bu teslim tam K1 veya gerçek satış açılışı kabulü değildir.

## 14 Ekim 2026 — Birim/paket politikası ve sürümlü eski PATCH (5. tur, N24 K1)

Teslim edilen: V38 migration `catalog_skus.sale_unit` (ADET, KUTU, PAKET, KOLI, GRAM, KG, LITRE, METRE) ve `package_quantity` (NUMERIC(14,3), >0) ekler. KUTU/PAKET/KOLI dışındaki birimlerde paket adedi DB check ile 1'dir; "12'li kutu" = KUTU + 12. ERP'nin serbest metin `unit` alanı değiştirilmez ve yeniden yorumlanmaz; bilinen ERP birim kodları (AD, KT, KG, GR, LT, MT…) `sale_unit` için eşlenir, bilinmeyen ADET kalır, ERP paket birimi için dönüşüm uydurulmaz (adet 1).

Aynı barkod iki farklı birim/paket adedine bağlanamaz: servis kontrolü okunur 409 verir, V38 trigger'ı (advisory lock'lu) yarışta son otoritedir. Trigger yalnız manuel (ADMIN) yazımı denetler, ERP senkronunu bloke etmez ancak ERP satırlarıyla da karşılaştırır. Aynı barkod + aynı paket içeriği eski "yinelenen barkod" kalite uyarısı olarak kalır.

Varyant API'si (`GET/PUT/POST .../variants`) `saleUnit` ve `packageQuantity` taşır; alanlar gönderilmezse eski istemci uyumludur (PUT'ta mevcut politika korunur, POST'ta ADET/1). Pakete geçerken adet zorunludur. Seçenek kombinasyonu benzersizliği `unique(product_id, variant_key)` ile DB'de zaten korunur; yarışta kaybeden 409 ve Türkçe mesaj alır. Eski ürün PATCH'i isteğe bağlı `skuVersion` kabul eder (ürün satırında `primarySkuId`/`primarySkuVersion`); sürüm uyuşmazsa 409. Birden fazla varyantı olan üründe sürümsüz SKU/barkod/fiyat/stok yazımı reddedilir; tek SKU'lu ürün geriye uyumludur. Panel ürün formu sürümü gönderir.

Mağaza: ürün detayında seçenek listesi ve "Satış birimi" satırı, sepet satırında "Satış birimi" gösterilir (ADET sessiz kalır). Panel: varyant oluşturma ve düzenleme formunda birim seçici ve paket adedi.

Kalan: sipariş satırı snapshot'ına birim/paket adedi eklenmedi (mevcut siparişler değişmedi); paket ↔ adet stok dönüşümü yok (stok SKU'nun kendi biriminde sayılır); toplu import birim sütunu yok; V38 ve yeni Java entegrasyon testleri Docker olmayan ortamda yerelde çalıştırılamadı, CI'da doğrulanmalı.
