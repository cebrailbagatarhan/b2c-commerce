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
