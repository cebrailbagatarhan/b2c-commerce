# Admin

29 Harf personel operasyon arayüzü için ayrı Next.js uygulaması.

## Gereksinim

- Node.js 24.21.0

## Komutlar

```bash
cd apps/admin
npm install
npm run typecheck
npm run build
npm run dev
```

Geliştirme adresi: http://localhost:3001

UI'deki rol kontrolleri güvenlik sınırı değildir; yetki `services/commerce-api` tarafından zorunlu tutulur. Operasyon ekranları N19 kapsamındadır.
