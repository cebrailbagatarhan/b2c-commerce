# N20 — SEO ve erişilebilirlik geçişi (8. tur)

Kapsam: 3.–7. turlarda eklenen mağaza sayfaları. Migration yok; API değişmedi.

## Yapılandırılmış veri
- `Organization`: ad, `url` ve gerçek `logo` (`/marka/logo`, kullanıcının verdiği marka görselinin baytlarını sunar). Site adresi tanımlı değilse url/logo yazılmaz.
- `WebSite` + `SearchAction`: hedef gerçek `/arama?q=` yoludur; site adresi yoksa eklenmez.
- `BreadcrumbList`: kategori, ürün ve koleksiyon detay sayfalarında (demo koleksiyonda yok).
- `Product`: fiyat TRY, stok bilgisinden `InStock/OutOfStock`; `aggregateRating` yalnız yayınlanmış gerçek yorum sayısı > 0 iken.
- Tüm JSON-LD `<script>` etiketleri istek başlığındaki CSP nonce'unu taşır (`app/components/json-ld.tsx`, `nonceFromCsp`). `unsafe-inline` açılmadı.

## Canonical ve indeks kuralı (kategori listeleri)
- Canonical her zaman temiz kategori adresidir; yalnız 2. ve sonraki sayfalarda `?page=N` korunur. İzleme (`utm_*`, `gclid`) ve tüm filtre/sıralama parametreleri atılır.
- Tek filtre (marka, fiyat sınırı veya özellik) ve sıralamasız görünüm indekslenebilir; canonical'ı temiz kategoriye gider.
- İki veya daha fazla filtre ya da herhangi bir sıralama: `noindex, follow`.
- Arama sonuçları her zaman `noindex`; sepet, ödeme, hesap, hesabım, sipariş takip ve karşılaştırma `noindex` ve `robots.txt` içinde engelli.
- Site genelinde indeksleme `STOREFRONT_INDEXING=enabled` olmadan kapalıdır.

## Başlık ve açıklama
- `<title>` son eki dahil en çok 60 karakter (`metaTitle`, kelime sınırından kısaltır).
- Açıklama 50–160 karakter (`metaDescription`); kısa/boş kaynak metin doğal bir Türkçe cümleyle tamamlanır, boşlukla doldurulmaz.
- Ürün ve kategori için OpenGraph ve Twitter kartı; görsel yalnız gerçek ürün görselinden veya kategori fotoğrafından gelir.

## Site haritası
Kategoriler, ürünler (API yayında olmayanı vermez) ve güncel koleksiyonlar (`/firsatlar/<slug>`) yer alır; özel alanlar yer almaz.

## Erişilebilirlik
- axe (WCAG 2.x A/AA, ciddi/kritik) fixture modunda taranan yeni sayfalar: hesabım (oturumlar, e-posta değişikliği, fiyat/stok alarmları, yorumlar; hesap API'si tarayıcıda taklit), e-posta onay/iptal/geri alma bağlantıları, kampanyalı sepet, fırsatlar, öneri paketinde "Bunu alanlar" rafı ve "Son baktıkların".
- Bulgu ve düzeltme: hesabım üst bandındaki küçük başlık koyu zeminde açık-zemin rengiyle yazılmıştı (renk kontrastı); rengi açıldı.
- Sepette görünmez `role="status"` canlı bölge: ilk yüklemede sessiz, adet/toplam/kampanya değişince "Sepet güncellendi: …" duyurur.
- Diyaloglar yerel `<dialog>` + `showModal()`: odak içeride kalır, Esc kapatır, odak açan düğmeye döner (test eklendi).

## Sınırlar
- Ürün sayfasındaki yorum ve fiyat/stok alarmı düğmeleri yalnız API kaynağında çizilir; bunların axe taraması API entegrasyon işindeki mevcut testlerde (`product-reviews-api-integration`) yapılır, fixture modunda taranamadı.
- Gerçek saha verisi (INP, gerçek cihaz/ağ) bu turda ölçülmedi; LCP/CLS etkisi için üst bölge çizimine dokunulmadı.
