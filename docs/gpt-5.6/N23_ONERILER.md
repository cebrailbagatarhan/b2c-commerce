# N23 — Veriye dayalı öneriler (7. tur)

Amaç: ürün sayfasında yalnız gerçekten olmuş davranışa dayanan, dürüst öneriler. Uydurma sinyal (sahte "X kişi baktı", dolgu ürün) yoktur.

## 1. "Bunu alanlar bunları da aldı"

- Kaynak: `PAID` ve iptal edilmemiş siparişlerin satırları; aynı siparişte birlikte bulunan ürün çiftleri. Tam iade edilmiş satır (iptal olmayan, `FAILED` olmayan iadelerin toplamı ≥ satır adedi) o sipariş için sayılmaz. Kısmi iade satırı düşürmez.
- Hesaplama `catalog_copurchase_pairs` tablosuna (V47) yazılır; API yalnız bu tabloyu okur, istekte sipariş taranmaz.
  - Zamanlanmış iş: `RECOMMENDATIONS_JOB_ENABLED` (**varsayılan kapalı**), aralık `RECOMMENDATIONS_JOB_INTERVAL_MS` (6 saat).
  - Panel `/birlikte-alinanlar` → "Şimdi hesapla" (ADMIN/MANAGEMENT, denetimli) ve son çalıştırma durumu (`catalog_copurchase_runs`).
  - Tablo her çalıştırmada baştan kurulur (aynı veri aynı sonuç, eski çift kalmaz); tek seferde tek hesaplama (advisory lock, 409).
  - Sınırlar: son `RECOMMENDATIONS_WINDOW_DAYS` (365) gün; 30'dan çok farklı ürünlü sipariş atlanır (ikili çarpım patlaması); ürün başına en çok 20 çift.
- **Sıralama (8. tur, V50).** Çiftler ham destek yerine `score = confidence × lift` ile sıralanır (`catalog_copurchase_pairs.confidence|lift|score`, yalnız toplam sayılardan türetilir). `confidence(A→B) = sipariş(A∧B) / sipariş(A)`, `lift = sipariş(A∧B) · N / (sipariş(A) · sipariş(B))`; N hesapta değerlendirilen (2–30 ürünlü) sipariş sayısı. Lift ≈ 1 her sepette olan çok satanı eler; confidence tek tük raslantıların lift'i şişirmesini keser. Eşitlikte destek, sonra hesap sayısı. `RECOMMENDATIONS_MIN_CONFIDENCE` (0–1, varsayılan 0) altındaki çiftler yazılmaz. Sıralama k tabanına dokunmaz: yalnız ≥3 sipariş ve ≥3 hesap eşiğini geçmiş çiftleri sıralar. V50 öncesi satırlar bir sonraki hesaplamaya kadar skor 0 ile destek sırasına düşer.
- **k-anonimlik gerekçesi.** Bir çift yalnız en az k farklı siparişte **ve** k farklı müşteri hesabında birlikte alındıysa saklanır; k = en az 3 (`RECOMMENDATIONS_MIN_SUPPORT` yalnız yükseltebilir, tablo CHECK'leri ve okuma sorgusu 3 tabanını ayrıca uygular). Tek sipariş ya da tek müşterinin tekrarlı alımı, o müşterinin ne aldığını açığa çıkaramaz. Tabloda sipariş/hesap kimliği yoktur, yalnız ürün çifti ve sayılar; genel API sayıları da döndürmez.
- Gösterim (okuma anında): yayında, aktif, fiyatlı SKU'su olan ve stokta (`stock_quantity > 0`) ürünler. Modelde "yakında gelecek" kavramı olmadığından yalnız stoktakiler gösterilir. Gizlenmiş çiftler, ürünün kendisi ve V29 ile elle seçilmiş tamamlayıcı ürünler çıkarılır (tamamlayıcı raf önce gelir, tekrar edilmez).
- Uç nokta: `GET /api/v1/catalog/products/{slug}/also-bought` (önbelleksiz, en çok 8, boş olabilir).
- Mağaza: ürün sayfasında sunucuda render edilen raf; kart puanları 6. turdaki sunucu puan yükleyicisiyle gelir. En az 2 ürün yoksa raf **hiç** render edilmez; sayfada en çok 4 kart gösterilir.

## 2. Yönetim kontrolü

- Bir çifti gizle/yeniden göster (sırasız çift, iki yönde; yeniden hesaplamada korunur): `PUT /api/v1/admin/recommendations/pairs/{a}/{b}`; denetim `RECOMMENDATION_PAIR_HIDE|UNHIDE`.
- Rafı tüm mağazada kapat/aç: `PUT /api/v1/admin/recommendations/settings`; denetim `RECOMMENDATION_SHELF_DISABLE|ENABLE`.
- Durum ve çift listesi: `GET /api/v1/admin/recommendations`, `GET .../pairs?q=`. Roller: ADMIN, MANAGEMENT.

## 3. "Son baktıkların" (yalnız istemci)

- `localStorage` anahtarı `29harf:recently-viewed:v1`; en çok 20 slug, çerez ve sunucu kaydı yok; ana sayfada ve ürün sayfasında gösterilir; "Temizle" anahtarı siler.
- Kartlar mevcut genel toplu uçla (`GET /api/v1/catalog/products?slugs=a,b`) getirilir; yayından kalkan ürün listeden düşer.
- **KVKK:** liste tarayıcıdan çıkmaz. Sunucuya giden tek şey, güncel ad/fiyatı sorgulamak için gönderilen **herkese açık ürün slug'larıdır**; kimlik, hesap, çerez veya geçmiş ilişkilendirmesi yoktur, kişi belirlenemez. Bu yüzden ayrıca aydınlatma/rıza çerezi gerekmez; yine de gizlilik metninde "cihazınızda saklanır" ifadesi yer almalıdır.

## Doğrulama

- Backend: `RecommendationIntegrationTests` (eşik, çok satan baskın olmaz, min. confidence, aşırı lift k tabanını aşamaz, hesap sayısı, iade, görünürlük, gizli çift, idempotent yeniden hesaplama, roller, denetim).
- Mağaza birim: `also-bought.test.mjs`, `recently-viewed.test.mjs`. Tarayıcı: `playwright.recommendations.config.ts` (fixture mağaza + sahte API, 320/1440 px, SSR puan). Panel: `admin-e2e/recommendations.spec.ts`.
- Açık: dönemsel (mevsimsel) ağırlık yok; "yakında gelecek" stok durumu modelde olmadığı için desteklenmiyor.
