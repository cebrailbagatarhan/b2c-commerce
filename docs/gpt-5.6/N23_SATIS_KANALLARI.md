# N23 — Satış kanalları: Google Merchant Center ürün akışı

Amaç: herkese açık mağaza kataloğunu Google Merchant Center'a (alışveriş reklamları ve ücretsiz listelemeler) RSS 2.0 + `g:` ad alanı XML'i olarak vermek. İlk kanal Google; aynı `FeedRow` projeksiyonu başka kanallar (ör. Trendyol/Hepsiburada gibi pazaryerleri kendi şemalarını ister) için ayrı bir oluşturucuyla kullanılabilir. Bu işte yalnız Google yapıldı.

## Şartname kaynağı

Alan kuralları Google'ın resmi sayfasından (`support.google.com/merchants/answer/7052112`, 18 Ekim 2026'da okundu) doğrulandı: `id` ≤ 50, `title` ≤ 150, `description` ≤ 5000, `brand` ≤ 70, `item_group_id` ≤ 50 karakter; `price` "sayı + ISO 4217" (`15.00 USD`) ve 0 olamaz; `availability` `in_stock|out_of_stock|preorder|backorder`; GTIN geçerli GS1 olmalı, tahmin edilmez; MPN yalnız üretici atamışsa; `identifier_exists` varsayılan `yes`; görseller en az 500x500 (uygulama 31 Ocak 2027). `shipping` biçimi o sayfada yoktu; Google'ın bilinen `g:shipping` alt öğeleri (`country`, `service`, `price`) kullanıldı, ad alanı `http://base.google.com/ns/1.0`. Kargo biçimi ve `title/link/description` öğelerinin ad alansız RSS öğeleri olarak verilmesi bu oturumda sayfadan doğrulanmadı, bilinen şartnameye dayanır; Merchant Center'daki ilk test getirmesinde doğrulanmalıdır.

## Ne üretilir

Kaynak: `catalog_products` (yayında, etkin, `published_at <= now()`) × etkin `catalog_skus`. Mağazanın kamuya açık katalog sorgusuyla aynı görünürlük kuralı; `fiyat1`, maliyet, ERP kimlikleri veya B2B alanları seçilmez ve çıktıda yer almaz (testle doğrulanır). Her SKU bir `<item>`:

| Google alanı | Kaynak |
|---|---|
| `g:id` | `sku_code` (≤ 50, aşarsa SKU dışarıda) |
| `title` | ürün adı + varyant seçenek etiketleri (`Kupa - Kırmızı - L`), 150 karakter |
| `description` | ürün açıklaması, HTML etiketleri temizlenir, 5000 karakter |
| `link` | `FEED_PUBLIC_BASE_URL/urun/{slug}` (varyanta özel adres yok: ürün sayfası varyant derin bağlantısı sunmuyor) |
| `g:image_link`, `g:additional_image_link` | SKU görselleri, yoksa ürün görselleri; göreli yol base URL ile mutlak yapılır; en çok 10 ek |
| `g:availability` | `stock_quantity >= 1` → `in_stock`, değilse `out_of_stock` (mağaza sayfasıyla aynı eşik) |
| `g:price` | `public_price`, `HALF_UP` ile 2 basamak, `123.45 TRY` (nokta, yerelden bağımsız); 0 veya boş → dışarıda |
| `g:condition` | `new` |
| `g:brand` | marka (70) |
| `g:gtin` | yalnız uzunluğu 8/12/13/14 ve mod-10 kontrol hanesi geçerli barkod. Dahili/geçersiz barkod gönderilmez |
| `g:identifier_exists` | GTIN yoksa `no` (MPN uydurulmaz; SKU kodu üretici parça no değildir) |
| `g:item_group_id` | ürün slug'ı (50'den uzunsa deterministik kısaltma + özet); bir ürünün tüm varyantları aynı grup |
| `g:color`, `g:size` | seçenek özellik kodu `renk/color` ve `beden/size/boyut/numara` ise |
| `g:product_type` | birincil kategori yolu (`Mutfak > Bardak`) |
| `g:shipping` | `TR`, "Standart", `pricing.shipping-gross`; ürün fiyatı ücretsiz kargo eşiğine eşit/üstüyse `0.00 TRY` (tek ürünlük sepet varsayımı) |

**İndirimli fiyat (`g:sale_price`) yoktur.** `catalog_skus.compare_at_price` Netsis'ten senkronize edilir ama mağaza bunu hiçbir yerde göstermez; sitede görünmeyen eski fiyatı Google'a vermek fiyat-uyuşmazlığı ihlalidir. Otomatik kampanyalar sepet düzeyinde (V44) hesaplanır, ürüne ait herkese açık bir indirimli fiyat değildir. Mağaza ürün sayfasında gerçek bir indirimli fiyat gösterdiğinde `sale_price` eklenmelidir.

### Dışarıda bırakma kuralları

Sıra: para birimi ≠ TRY (`UNSUPPORTED_CURRENCY`), ağırlık/hacim/uzunluk birimi KG/GRAM/LITRE/METRE (`UNSUPPORTED_SALE_UNIT`; birim fiyatı gerekir), fiyat yok/0 (`MISSING_PRICE`), SKU yok (`MISSING_SKU`), SKU > 50 (`ID_TOO_LONG`), geçerli görsel yok (`MISSING_IMAGE`; `http(s)://` veya `/` ile başlamayan, boşluk içeren, `javascript:` vb. reddedilir), marka yok (`MISSING_BRAND`), açıklama yok (`MISSING_DESCRIPTION`), `FEED_MAX_ITEMS` aşımı (`MAX_ITEMS_EXCEEDED`). Stokta olmayan SKU dışarıda kalmaz, `out_of_stock` olarak yer alır.

Uyarılar (SKU akışta kalır): `MISSING_GTIN`, `INVALID_GTIN`.

XML: `& < > " '` kaçışlanır, XML 1.0'da geçersiz karakterler (kontrol karakterleri, çift yarı vekil, U+FFFE/FFFF) atılır; metin UTF-8. Testte akış DOM ile ayrıştırılır ve metinler gidiş-dönüş doğrulanır.

## Servis, adres, önbellek

- İş kuralları Java'dadır (`com.harf29.commerce.salesfeed`). Uç nokta `GET /api/v1/catalog/feeds/google-merchant.xml`; mağazada kalıcı kısa adres **`/feeds/google-merchant.xml`** (Next rotası yalnız `token` ve `If-None-Match`'i iletir, iş kuralı içermez). Uzun adres de mağaza BFF'i üzerinden erişilebilir ve aynı kapıdan geçer.
- **Özellik bayrağı varsayılan kapalı.** `FEED_GOOGLE_MERCHANT_ENABLED=true` ve geçerli `FEED_PUBLIC_BASE_URL` yoksa 404 (bilinmeyen yol gibi). Base URL için varsayılan yoktur.
- **Önbellek:** akış yerel katalog projeksiyonundan üretilir (istekte ERP'ye veya Netsis'e gidilmez), bellekte `FEED_CACHE_SECONDS` (900) tutulur, yeniden üretim tek seferliktir (kilit), yeniden üretim hata verirse son başarılı akış sunulur; hiç akış yoksa 503. `ETag` (içerik SHA-256) + `If-None-Match` → 304. Redis `PublicCatalogCache` kullanılmadı: değer büyük bir bayt dizisidir ve `CATALOG_CACHE_ENABLED` kapalıyken no-op olurdu. Çok kopyalı kurulumda her kopya kendi belleğini kurar.
- **Belirteç kararı:** isteğe bağlı `FEED_GOOGLE_MERCHANT_TOKEN`. Veri zaten herkese açık katalogdur, bu yüzden boş bırakmak geçerlidir; ancak Merchant Center adresini tarayıcılar/botlar kazımasın diye üretimde önerilir. Doluysa `?token=` sabit zamanlı karşılaştırılır (eksik/yanlış: 403) ve yanıt `Cache-Control: private` olur. Belirteç URL'de olduğundan erişim günlüklerinde görünebilir; sızarsa değiştirilir ve Merchant Center'daki adres güncellenir. Panel ve günlükler belirteci göstermez. Yanıtta `X-Robots-Tag: noindex`.
- Gecikme: fiyat/stok Google'a en çok `FEED_CACHE_SECONDS` + Google'ın getirme aralığı kadar gecikmeyle yansır; Merchant Center'da otomatik öğe güncellemelerinin kapalı olması gerekir (yanlış fiyat riski için).

## Panel

`/satis-kanallari` ("Satış kanalları", ADMIN/MANAGEMENT/CONTENT, salt okunur; `GET /api/v1/admin/feeds/google-merchant`): durum (kapalı nedeni: bayrak veya base URL), son oluşturma, akıştaki SKU, dışarıda kalan SKU ve nedenleri, uyarılar, belirteç gerekli mi (değeri gösterilmez). Migration yok.

## Doğrulama

- Birim: `GoogleMerchantFeedBuilderTests` (eşleme, fiyat biçimi/yuvarlama, 0 fiyat, kargo eşiği, stok, GTIN kontrol hanesi, dışarıda bırakma sayaçları, görsel çözümleme, varyant gruplama/renk/beden/başlık, kod noktası kısaltma, kaçışlama, XML iyi biçimlilik, üst sınır, sızıntı, ETag).
- Entegrasyon (PostgreSQL): `GoogleMerchantFeedIntegrationTests` (belirteç 403/200, yalnız yayında+fiyatlı+görselli SKU'lar, varyant `item_group_id`, GTIN, 304, önbellekte kalma, panel durumu), `GoogleMerchantFeedDisabledIntegrationTests` (varsayılan 404, geçersiz base URL kapalı).
- Açık: Merchant Center'a gerçek yükleme/teşhis bu oturumda yapılamadı (hesap ve herkese açık adres yok). `g:google_product_category` eşlemesi yok (kategori → Google taksonomisi iş kararı). Varyanta özel ürün bağlantısı için mağazada seçili varyantı URL'den açma yok. `sale_price` yok (yukarıya bakın). Diğer kanallar (pazaryerleri, Meta) yapılmadı.
