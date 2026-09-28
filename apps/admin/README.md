# Admin

29 Harf personel operasyon arayüzü için ayrı Next.js uygulaması.

## Gereksinim

- Node.js 24.21.0

## Komutlar

```bash
cd apps/admin
npm ci
npm run typecheck
npm run build
npm run dev
```

Geliştirme adresi: http://localhost:3001

UI'deki rol kontrolleri güvenlik sınırı değildir; yetki `services/commerce-api` tarafından zorunlu tutulur. Operasyon ekranları N19 kapsamındadır.


## Sayfalar

| Adres | Bölüm | Roller |
|---|---|---|
| `/` | Özet ve yetkiye uygun kısayollar | Giriş yapmış personel; metrikler ADMIN/MANAGEMENT/SUPPORT |
| `/urunler` | Ürünler, medya ve katalog senkronizasyonu | ADMIN, MANAGEMENT, CONTENT |
| `/kampanyalar` | Kampanya ve kuponlar | ADMIN, MANAGEMENT, CONTENT |
| `/uyeler` | Üye listesi | ADMIN, MANAGEMENT, SUPPORT |
| `/uyeler/[accountId]` | Üye bilgisi, giriş ve sipariş geçmişi | ADMIN, MANAGEMENT, SUPPORT |
| `/siparisler` | Siparişler | ADMIN, MANAGEMENT, SUPPORT |
| `/bildirimler` | Bildirim kuyruğu ve yeniden deneme | ADMIN, MANAGEMENT, SUPPORT |
| `/satis-tahmini` | Satış tahminleri | ADMIN, MANAGEMENT |
| `/stok-talep` | SKU talebi ve stok görünümü | ADMIN, MANAGEMENT, WAREHOUSE |

`app/(panel)/layout.tsx` ortak oturum ve menüyü korur; her route ayrı bileşen yükler. Tek sayfalık dashboard kaldırıldı. Menü bağlantıları gerçek URL'lerdir; doğrudan açma, yenileme, geri/ileri gezinme desteklenir. Masaüstünde sol menü, mobilde açılır menü kullanılır. Yetkisiz bölümün veri bileşeni mount edilmez; API yetkisi backend'de zorunlu kalır. Her sayfa yalnız ilgili veriyi yükler. Route değişiminde yeni özet, üye, sipariş, bildirim ve tahmin okuma istekleri iptal edilir; 401 yanıtı oturumu temizler ve aynı adreste giriş formuna döner. Başarısız çıkışta mevcut ekran korunur.

Doğrulama: `apps/storefront` içinden `npx playwright test --config playwright.admin.config.ts`. Testler izole yanıtlarla route ayrımı, rol menüleri, doğrudan URL/giriş, üye detayı, geri/ileri, bildirim yeniden deneme, 401 ve mobil görünümü kontrol eder; gerçek personel/production işlemi değildir.

28 Eylül 2026 yayın kısıtı: çalışma taslak PR #34'te tutulur. Main'e birleştirme ve canlı deployment yapılmaz.
