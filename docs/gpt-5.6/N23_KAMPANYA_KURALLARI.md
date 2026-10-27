# N23 — Otomatik sepet kampanyaları: kurallar, birleşim politikası ve sınırlar

Bu belge sunucu fiyat teklifinde (`/api/v1/pricing/quote`) uygulanan otomatik kampanyaları tanımlar. Tüm tutarlar Java `BigDecimal` ve veritabanı `NUMERIC` ile hesaplanır; istemciden gelen hiçbir tutara güvenilmez. Gerçek ERP/Netsis fiyatı veya ödeme sağlayıcısı bu işin parçası değildir.

## Kampanya tipleri

| Tip | Alanlar | Davranış |
| --- | --- | --- |
| `PERCENT_OFF` | yüzde (0 < y ≤ 100), hedef: kategori / marka / ürün | Hedefteki satırların brüt toplamının yüzdesi |
| `THRESHOLD_FIXED` | eşik (KDV dahil), sabit TL indirim, hedef: tüm sepet veya kategori / marka / ürün | Hedefteki (başka kampanyaya ayrılmamış) satırların brüt ara toplamı eşiğe eşit veya büyükse sabit tutar; indirim ara toplamı geçemez |
| `BUY_X_PAY_Y` | X (2–20), Y (1 ≤ Y < X), hedef: kategori / marka / ürün | Hedef kümedeki birimler arasında her X birimde (X − Y) en ucuz birim bedava. Satırlar arası çalışır; ondalıklı adetli (kg, metre) satırlar bu kampanyaya katılmaz |

Ortak alanlar: müşteriye görünen Türkçe ad (en çok 120 karakter), başlangıç / bitiş (Europe/Istanbul; bitiş dışarıda), etkin bayrağı, öncelik (0–10000), sipariş başına en fazla indirim (isteğe bağlı), kuponla birleşebilir bayrağı. Hedef anahtarları kategori / marka / ürün slug'larıdır ve var olmaları sunucuda doğrulanır. Kategori hedefi **alt kategorileri kapsar**: ürünün kendi etkin kategorileri ve etkin üst kategorileri eşleşir (zincir, ilk etkin olmayan üst kategoride kesilir). Bu **kuponlardan farklıdır**: kuponlar doğrudan kategori üyeliğine bakmaya devam eder (`CatalogPriceRepository.matchesTarget`); canlı kuponların kapsamı sessizce genişlemesin diye değiştirilmedi. Ürün sayfası rozeti kampanyayla aynı kalıtımı kullanır. Panelde hedefler aranabilir seçicilerle (kategori, marka, ürün; etiketli, klavye erişilebilir) seçilir; sunucu doğrulaması aynıdır.

## Değerlendirme sırası

1. Şu anda etkin ve penceresi içindeki kurallar, **öncelik küçükten büyüğe, eşitse kimlik küçükten büyüğe** sıralanır. Girdi sırası sonucu değiştirmez (test edilir).
2. Bir satır **en fazla bir kampanya** alır. Bir kural yalnız henüz ayrılmamış satırlara bakar; indirim üretirse o satırları ayırır. İndirim üretmeyen kural (eşik sağlanmadı, yetersiz adet) satır ayırmaz, sonraki kural o satırı alabilir. `BUY_X_PAY_Y` indirim ürettiğinde satırın tamamı o kampanyaya ayrılır.
3. Satır indirimleri hiçbir koşulda satır brütünü aşamaz; satır sıfırın altına inmez.

## Yuvarlama

- Kampanya toplamı kuruşa **HALF_UP** yuvarlanır (örn. 10,05 TL × %15 = 1,5075 → 1,51).
- Toplam indirim satırlara brüt tutar oranında dağıtılır: önce aşağı yuvarlanmış tam kuruşlar, kalan kuruşlar en büyük kesir kalanına sahip satırlara (eşitlikte satır sırasına göre) verilir. Dağıtım toplamı her zaman indirim toplamına tam eşittir; hiçbir satır negatif indirim almaz.
- Sipariş başına üst sınır aşılırsa kuralın satır indirimleri aynı yöntemle orantılı küçültülür.

## KDV

Mevcut kupon kuralıyla birebir aynı: indirim **brüt (KDV dahil)** tutardan düşülür, indirimli brütten satırın KDV oranıyla net ve KDV ayrılır (`net = brüt / (1 + oran)`, HALF_UP; KDV = brüt − net). Kargo bedeli ve kargo KDV'si değişmez. Ücretsiz kargo eşiği kampanya ve kupon sonrası ürün toplamına bakar.

## Kuponla birleşim politikası

Sıra: önce otomatik kampanyalar, sonra kupon.

- `stackable_with_coupon = true`: kampanya sonrası kalan tutar kupon tabanıdır; kupon bu tabanın üzerinden hesaplanır (yüzde kupon indirimli tutara uygulanır).
- `stackable_with_coupon = false`: kampanyanın ayırdığı satırlar kupon tabanına **girmez**; kupon yalnız diğer uygun satırlara uygulanır.
- Kuponun hedefindeki tüm satırlar kampanyaya takılırsa veya tabanı sıfıra inerse teklif "Kupon, kampanyalı ürünlerle birlikte kullanılamaz." (veya hedef eşleşmiyorsa mevcut mesaj) ile reddedilir; kupon tüketilmez.
- Kuponsuz sepetlerde davranış önceki sürümle aynıdır (kupon tutarı ve dağıtımı değişmedi).

## Teklif, sipariş ve iade

- Teklif: `discount` = `promotionDiscount` + `couponDiscount`; satırda `promotionDiscount`, `promotionId`, `promotionName`; teklifte `promotions[]` (id, ad, tip, tutar, kuponla birleşir mi).
- Sipariş: `commerce_orders.discount` toplam indirimdir (geriye uyumlu), `promotion_discount` kampanya payıdır. Satırda `promotion_id`, `promotion_name`, `promotion_discount` anlık kaydedilir; `commerce_order_promotions` kampanya başına toplamı tutar. Kural sonradan değişse veya silinse bile sipariş geçmişi değişmez (FK yoktur).
- Checkout parmak izi satır başına kampanya kimliği ve tutarını içerir; kural değişirse müşteriye güncel teklif yeniden onaylatılır.
- İade: `RefundAllocator` satırın **ödenen** brütünü (`original_gross − discount`, kampanya + kupon payı düşülmüş) adetle orantılı iade eder; son birim kalanı alır. Kampanyalı satırda toplam iade, ödenen tutara tam eşittir (birim testleriyle doğrulandı).

## Yönetim ve denetim

- `GET /api/v1/admin/promotions`, `GET /api/v1/admin/promotions/{id}`: ADMIN, MANAGEMENT, CONTENT (CONTENT yalnız görür).
- `POST /api/v1/admin/promotions`, `PUT /api/v1/admin/promotions/{id}`: yalnız ADMIN, MANAGEMENT; CSRF zorunlu.
- Güncelleme iyimser sürüm kontrollüdür: gövdedeki `version` mevcut sürümle aynı değilse 409. Eşzamanlı iki düzenlemeden yalnız biri kazanır (satır kilidi).
- Her kayıt `pricing_promotion_versions` tablosuna tam kural durumunu yeni sürüm olarak ekler; `PROMOTION_CREATE` / `PROMOTION_UPDATE` denetim olayı yazılır. Silme yoktur; kural pasife alınır.
- Herkese açık: `GET /api/v1/marketing/promotions/product/{slug}` yalnız şu an etkin `BUY_X_PAY_Y` kurallarını döndürür (ürün sayfası rozeti). Geri sayım, "son X ürün" veya sahte kıtlık bilgisi yoktur.
- Rapor: `GET /api/v1/admin/analytics/sales-report/promotions` (ADMIN, MANAGEMENT) yalnız toplamlar: kampanya başına sipariş sayısı ve indirim; genel özet `promotionDiscount` içerir. Kupon raporu artık yalnız kupon payını gösterir (`discount − promotion_discount`).

## Sınırlar ve bilinen kısıtlar

- Bir satır tek kampanya alır; kampanyalar birbirine yığılmaz.
- Eşik kampanyası, daha önce ayrılmamış satırlar üzerinden değerlendirilir; yüksek öncelikli bir kampanya satırları aldıysa eşik kalan tutara bakar.
- `BUY_X_PAY_Y` yalnız tam sayı adetlerde çalışır ve satırın tamamını ayırır (aynı satırdaki diğer birimlere başka kampanya uygulanmaz).
- Kategori kalıtımı yalnız kampanyalarda vardır (kuponda yok); aynı kampanyada hem üst hem alt kategori seçmek gereksizdir. Her kampanya için en çok 50 hedef.
- Kullanım limiti, müşteri başına limit ve kupon üretme bu kapsamda yoktur.
- Kampanya penceresi sunucu saatine (`now()`) göre değerlendirilir; yönetim ekranı saatleri Europe/Istanbul (+03:00) girer ve gösterir.
- Kampanya düzenlemesi açık sepetlerin teklifine hemen yansır; checkout'ta toplam değişirse müşteri güncel teklifi yeniden onaylar. Sipariş oluşturulduktan sonra değişiklik etkilemez.
