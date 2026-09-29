# N25 — Koleksiyonlar ve ürün karşılaştırma

29 Eylül 2026. Tek satıcılı 29 Harf AVM için uygulanmıştır. A101'in tarihli kampanya keşfi ve Hepsiburada'nın ürün karşılaştırma yaklaşımı, mevcut katalog/kampanya altyapısına uyarlanır. Rakiplerin görselleri veya özel yazılımları kopyalanmaz. Yayın kapalı kalır.

## Kullanıcı akışları

- `/firsatlar`: Haftanın fırsatları ve önümüzdeki 7 gün içinde başlayacak Yakında sekmesi. Koleksiyon listesi ve ürünleri 24'er sayfalanır.
- `/firsatlar/{slug}`: ad, açıklama, Türkiye saatine göre başlangıç/bitiş, ilgili public ürünler. Gelecek kampanyada kupon kodu görünmez; gösterilen tutarın bugünkü katalog fiyatı olduğu belirtilir. İndirim ödeme öncesinde sunucuda doğrulanır.
- Taslak, duraklatılmış, süresi bitmiş, yedi günden uzak veya kuponu kullanılamayan kampanya listeden çıkar ve detay adresi 404 döner.
- Ürün kartı ve detayında Karşılaştır düğmesi. Aynı ana kategoriden en fazla 4 ürün; seçim bu tarayıcıda saklanır, temizlenebilir ve diğer sekmelerle eşitlenir. Yerel saklama kapalıysa mevcut sekmede kullanılabilir.
- `/karsilastir?urun=a&urun=b`: 2–4 ürün, varyant seçimi, fiyat, stok durumu, SKU, açıklama, mevcut ürün/variant özellikleri. Yalnız farklar, ürün çıkarma ve güncel fiyat/stok yenileme. Mobil tablo kendi alanında yatay kayar.
- Eksik özellik `Belirtilmemiş` gösterilir. Garanti/ölçü uydurulmaz; birim dönüşümü veya farklı kategorileri eşitleme yapılmaz. Stok rezervasyonu karşılaştırma anında yapılmaz.

## Yönetim ve teknik sınırlar

Mevcut Kampanyalar sayfasında ACTIVE durumu, hedef ALL/CATEGORY/PRODUCT ve tarih aralığı yeterlidir. Ayrı kampanya tabanı oluşturulmaz. Tarih girişi ve gösterimi Europe/Istanbul / UTC+3; panelde görünürlük durumu ve mağaza yolu gösterilir. Ürün hedefi için tüm katalogda ad/SKU/barkod araması ilk 25 sonucu getirir; başlangıçtaki 500 kayıt sınırının dışına erişilir. Sonuç sayfalaması henüz yoktur.

Yeni endpointler OpenAPI 0.14.0'da tanımlıdır: `GET /api/v1/marketing/collections`, `GET /api/v1/marketing/collections/{slug}`, `GET /api/v1/catalog/compare`. Yanıtlar `no-store`; karşılaştırma fiyat/stok için public repository'yi doğrudan okur. Liste/sayı ve çoklu ürün okumaları repeatable-read snapshot'ındadır. Aktif, yayınlanmış, aktif ana kategorili ve fiyatlı SKU'su olan ürünler çıkar; ERP maliyet/cari verileri açılmaz.

Mevcut V1–V14 korunur; yeni migration, gerçek DB değişikliği veya sağlayıcı bağlantısı yoktur. Test verisi yalnız CI fixture'ına eklenir. API hatasında demo veriye geçilmez; demo yalnız açık fixture ayarında ve etiketlenerek gösterilir.

## Doğrulama

API testleri görünürlük, tarih penceresi, kupon limiti, kapsam, public sınır, 2–4 ürün kuralı, aynı kategori, kayıp ürün, varyant/özellik ve fiyat/stok yenilemeyi kapsar. Browser testleri 320/1440 px koleksiyon/karşılaştırma, kalıcı seçim, çıkarma, farklı kategori reddi ve admin UTC+3 kaydını kapsar. Gerçek PostgreSQL → API → mağaza testi 390 px iki varyant, stok, fiyat, özellik ve koleksiyon kapsamını doğrular. [Platform CI 36529802619](https://github.com/cebrailbagatarhan/29harf-b2b-laravel/actions/runs/36529802619), kod `44c99683512b9773999b70b0548416e6b2c8051a`: altı iş başarılı; API 67, admin 35, storefront 20, gerçek DB zinciri 5 test. 320/1440 px ve gerçek DB 390 px ekranları görsel olarak incelendi. Ayrıntılı kanıt ve ilk tur düzeltmeleri ILERLEME kaydındadır.

## Sonraki uygulayıcıya sıra ve kabul ölçütleri

1. N24 K1: SKU/varyant yönetimi; backend sahiplik, optimistic version, audit, mükerrer kod ve sipariş snapshot testleri.
2. N24 K2: gerçek barkod kodlayıcı, etiket ölçüleri/PDF ve bağımsız okuyucu testi. K3: önizlemeli, satır hatalı, tekrar güvenli CSV/XLSX import.
3. Koleksiyon geliştirmesi: isteğe bağlı afiş yükleme, alt metin, mobil/masaüstü kırpma; çoklu manuel ürün sırası için ilişki tablosu ve additive migration. Silinmiş/yayından kalkmış ürün filtreleri, yetki/audit, 25 üstü seçici sayfalaması ve mobil düzenleme testi zorunlu. Mevcut ALL/CATEGORY/tek PRODUCT kapsamını gizlice değiştirme.
4. Karşılaştırma kalitesi: kategoriye özel zorunlu özellik şeması ve birim sözlüğü. Değişim migrasyonunu veri denetimiyle yap; farklı ölçüleri eşit gibi sunma. Paylaşılan listede yayın dışı ürün olursa şu anda bütün karşılaştırma durur; kısmi görünüm ayrı ürün kararıdır.
5. Stok habercisi, doğrulanmış yorumlar ve kampanya dönüşüm analizi N24 P1/P2 sırasıyla. Bildirim sağlayıcısı, izin ve outbox teslim kanıtı olmadan çalışıyor diye raporlama.
6. Gerçek satış açılışı ayrı P0: Netsis/ödeme/kargo/fatura sözleşmeleri, staging restore, idempotency ve gerçek sandbox kabulü. Main'e birleştirme canlıyı açmaz; N21 deployment duraklatması kullanıcı açıkça istemedikçe kaldırılmaz.
