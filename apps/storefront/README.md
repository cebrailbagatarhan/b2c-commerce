# Storefront

29 Harf AVM müşteri mağazası için Next.js App Router çalışma alanı.

## Gereksinim

- Node.js 24.21.0

## Komutlar

```bash
cd apps/storefront
npm install
npm run typecheck
npm run build
npm run dev
```

Geliştirme adresi: http://localhost:3000

İş kuralları `services/commerce-api` içinde kalır. Legacy Laravel runtime'ına bağımlılık kurulmaz. N02 tasarım sistemini, N03 gerçek mağaza önizlemesini ekler.
