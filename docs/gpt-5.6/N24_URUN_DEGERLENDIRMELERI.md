# N24 P2 — Doğrulanmış ürün değerlendirmeleri

V39 (`product_reviews`, `product_reviews_counted` görünümü). Ürün soru-cevap (V27) kalıplarını izler.

## Kim değerlendirebilir

- Giriş yapmış, e-postası doğrulanmış müşteri.
- Ürünü içeren sipariş **PAID** ve **teslim edilmiş** (`commerce_orders.fulfilment_status = 'DELIVERED'`; bu durum, tüm aktif gönderiler `commerce_shipments.status = 'DELIVERED'` olunca kargo zaman çizelgesi veya elle güncelleme ile oluşur) olmalı.
- Satır tamamen iade edilmemiş olmalı (aşağıdaki politika).
- Müşteri başına ürün başına tek değerlendirme: `ux_product_reviews_account_product` (kısmi unique, `account_id` NULL olunca anonim satırlar etkilenmez). Yalnız **reddedilmiş** değerlendirme düzeltilip yeniden gönderilebilir (satır güncellenir, tekrar PENDING).
- Sipariş satırı anlık görüntüsü: `order_id`, `line_no`, `sku_code`, `product_name` saklanır.

## İade edilmiş satın alma politikası

- **Tamamen iade edilen satır** (BAŞARISIZ olmayan iadelerin `payment_refund_lines.quantity` toplamı >= satır adedi): yeni değerlendirme yazılamaz (403 "İadesi tamamlanan ürünler değerlendirilemez."), "Değerlendirme bekleyen ürünler"de görünmez; var olan **yayınlanmış** değerlendirme herkese açık listeden ve **ortalama/adetten çıkar**. Kayıt silinmez; yazar Hesabım'da "puana sayılmıyor" notunu görür, personel kuyrukta "tamamen iade edilmiş" bilgisini görür.
- **Kısmi iade** (adet bazında satırın tamamı değil): değerlendirme sayılmaya devam eder.
- İade FAILED ise etkisizdir (`needs_attention` olan FAILED iade, tahsilat belirsiz olduğundan muhafazakâr biçimde "iade edilmiş" sayılır).
- Hesap, okuma anında `product_reviews_counted` görünümünden yapılır; hiçbir ortalama saklanmaz. İade sonradan gelse de kendiliğinden düzelir, geri alınırsa (FAILED) kendiliğinden geri gelir. Bu görünüm sipariş durumunun `PAID` olmasını da ister.
- İade talebi (`return_requests`) tek başına etkili değildir; yalnız para iadesi kaydı sayılır. Ürünün teslim alınıp iade edilmesine rağmen para iadesi yapılmayan (örn. değişim) satırın değerlendirmesi sayılır.
- Eşik ve politika işletmeyle teyit edilecek bir varsayımdır (AGENTS.md: sahte puan yok, ama iade sonrası yorumun kalıp kalmayacağı iş kararıdır).

## Puan hesabı

- Yalnızca `product_reviews_counted` (PUBLISHED + PAID sipariş + tamamen iade edilmemiş satır) sayılır.
- Ortalama sunucuda `BigDecimal`: toplam / adet, 1 ondalık, `HALF_UP`. Değerlendirme yoksa `count = 0`, `average = null`; varsayılan yıldız yoktur.
- Ürün kartı yalnız `count > 0` iken `★ 4,3 (12)` gösterir (`GET /api/v1/catalog/ratings?slugs=…`, en fazla 48 slug, tarayıcıda gruplanır). Ürün sayfası JSON-LD'si `aggregateRating`'i yalnız `count > 0` iken yazar.
- Uç nokta hata verirse ürün sayfası bozulmaz: bölüm "Değerlendirmeler şu anda yüklenemedi." der, JSON-LD'de puan olmaz, kartlarda puan görünmez.

## Moderasyon ve kötüye kullanım

- Durumlar: PENDING → PUBLISHED / REJECTED; PUBLISHED ↔ HIDDEN. Reddetme gerekçe ister; her geçiş `staff_audit_events` kaydıdır (`PRODUCT_REVIEW_*`). Roller Q&A ile aynı: ADMIN, MANAGEMENT, SUPPORT, CONTENT.
- Puan 1–5; başlık (3–120) ve metin (10–2000) isteğe bağlı. URL, e-posta ve telefon içeren metin reddedilir (`ProductQaRules.contactProblem` ortak). Yalnız puan da geçerlidir ve yine moderasyondan geçer.
- Hız sınırı: hesap başına `PRODUCT_REVIEW_MAX_PER_WINDOW` (5), istemci adresi başına 4 katı; bekleyen sınırı `PRODUCT_REVIEW_MAX_PENDING_PER_ACCOUNT` (10). `clientRequestId` ile idempotent (aynı içerik 200, farklı içerik 409).
- Mağaza yanıtı isteğe bağlı, yazar her zaman "29 Harf AVM"; düzenlemede önceki metin denetim kaydında kalır.
- Yazan kişi maskelenir ("A*** Y.", yoksa "Müşteri"); e-posta, hesap numarası ve sipariş anahtarı herkese açık yanıtta yoktur.

## KVKK

- Veri dökümü `productReviews` içerir (puan, başlık, metin, durum, gerekçe, SKU, sipariş anahtarı, mağaza yanıtı).
- Hesap silinince PENDING/REJECTED silinir; PUBLISHED/HIDDEN anonimleşir (`account_id` NULL, "Müşteri"). Sipariş satırı başvurusu yasal saklama nedeniyle kalır.

## Uç noktalar

Herkese açık: `GET /api/v1/catalog/products/{slug}/reviews`, `GET /api/v1/catalog/ratings`.
Müşteri: `GET|POST /api/v1/account/product-reviews`, `GET /api/v1/account/product-reviews/awaiting`.
Personel: `GET /api/v1/admin/product-reviews`, `GET …/{id}`, `POST …/{id}/publish|reject|hide|reply`.

## Arayüz

Mağaza: ürün sayfasında "Değerlendirmeler" (özet, dağılım, liste, yazma formu), kartlarda gerçek puan, Hesabım'da "Değerlendirme bekleyen ürünler" ve "Değerlendirmelerim". Panel: `/degerlendirmeler`.

## Doğrulama notu

`e2e/product-reviews-api-integration.spec.ts` gerçek API ve veritabanı ister; sipariş/teslimat/iade durumunu psql ile hazırlar, bu yüzden yalnız `STOREFRONT_REVIEW_E2E_PSQL` verilince çalışır (CI iş akışına henüz bağlanmadı).
