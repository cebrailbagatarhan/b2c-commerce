# Storefront

29 Harf AVM müşteri mağazası için Next.js App Router çalışma alanı.

## Gereksinim

- Node.js 24.21.0

## Komutlar

```bash
cd apps/storefront
npm ci
npm run typecheck
npm run build
npm run dev
```

Geliştirme adresi: http://localhost:3000

İş kuralları `services/commerce-api` içinde kalır. Ortam ayarları ve üç servisin dağıtımı için [kök rehberi](../../README.md) okuyun.

## SEO ortam değişkenleri (N20)

| Değişken | Varsayılan | Açıklama |
| --- | --- | --- |
| `STOREFRONT_SITE_URL` | boş | Canonical, sitemap, Open Graph ve JSON-LD için mutlak site adresi (örn. `https://www.ornek.com`). Boşsa canonical/sitemap URL'leri üretilmez. |
| `STOREFRONT_INDEXING` | `disabled` | Yalnız `enabled` değeri indekslemeyi açar. Kapalıyken `robots.txt` her şeyi yasaklar, sitemap boş döner ve tüm sayfalar `noindex` olur. |

Açıkken bile `/hesabim`, `/hesap`, `/sepet`, `/odeme`, `/siparis-takip`, `/api`, `/ui-kit`, `/karsilastir` ve `/arama` robots'ta yasaktır ve sayfaları `noindex` yayınlar. Sitemap verisi `GET /api/v1/catalog/sitemap` uç noktasından gelir.

## Erişilebilirlik taraması (N20)

`@axe-core/playwright` ile `e2e/accessibility.spec.ts` (mağaza, fixture katalog) ve `admin-e2e/accessibility.spec.ts` (yönetim paneli, taklit API yanıtları) WCAG 2.x A/AA kurallarını tarar; **serious/critical** ihlal testi düşürür. Mağaza taraması `npm run test:ui` içinde, panel taraması `npx playwright test --config playwright.admin.config.ts` içinde çalışır (önce `apps/admin` için `npm run build`). Otomatik tarama klavye ve ekran okuyucu deneyimini kanıtlamaz; elle kontrolün yerine geçmez.

## Performans ölçümü: LCP ve CLS (N20)

Tekrarlanabilir **laboratuvar** ölçümüdür; CI kapısı değildir ve saha verisi (INP dahil) üretmez.

```bash
cd apps/storefront
npm run build            # fixture modunda üretim derlemesi (STOREFRONT_CATALOG_SOURCE ayarlanmaz)
npm run measure:vitals   # seçenekler: --runs=5 --port=3790 --pages=/,/kategori/kirtasiye
```

Betik `next start` ile mağazayı fixture katalogla açar, Playwright/Chromium ile iki profili sırayla ölçer ve `test-results/web-vitals.json` dosyasını yazar (her koşunun LCP/CLS değeri, medyan, LCP öğesi, makine ve tarayıcı bilgisi):

- `mobile-4g-cpu4x`: Pixel 7 emülasyonu, 4x CPU yavaşlatma, 1,6 Mbps indirme / 750 Kbps yükleme / 150 ms RTT (CDP ile uygulanan kısıtlama; Lighthouse simülasyonuyla birebir karşılaştırılamaz).
- `desktop-unthrottled`: 1440x900, kısıtlama yok.

Sonuçlar yalnız ölçüm koşulları için geçerlidir: yerel makine, localhost (CDN yok), fixture katalog (demo ürünler, ürün fotoğrafı yok; ürün sayfasında LCP başlık metnidir). Hedefler (LCP ≤ 2,5 s, CLS ≤ 0,1) gerçek katalog ve CDN ile, mümkünse saha verisiyle ayrıca doğrulanmalıdır.
