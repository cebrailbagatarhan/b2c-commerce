# OpenAPI contracts

Frontend ve backend arasındaki HTTP sözleşmesinin kaynak alanı.

## Gereksinim

- Node.js 24.21.0

## Komutlar

```bash
cd contracts/openapi
npm install
npm run generate
npm run typecheck
```

Kaynak sözleşme `commerce-api.yaml`; üretilen TypeScript şeması `src/schema.d.ts` dosyasıdır. CI üretim + typecheck ile sözleşme drift'ini yakalar.
