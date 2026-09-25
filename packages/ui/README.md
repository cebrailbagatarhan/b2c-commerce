# UI

Storefront ve admin tarafından paylaşılacak 29 Harf React tasarım sistemi.

## Marka kararı

Mevcut `public/dist/img/logo.svg` incelendi: 29 Harf işaretini taşıyor ancak alt metni **“AVM B2B”**. Yeni B2C storefront için doğrudan kullanılmıyor. Yetkili B2C logo varlığı sağlanana kadar `BrandLogo` bileşenindeki geçici **29 Harf AVM** yazı markası kullanılacak.

## İçerik

- renk, tipografi, boşluk, radius ve gölge token'ları
- erişilebilir `Button`, `TextInput`
- inline SVG ikon seti
- `ProductCard`
- responsive `Header`
- native dialog tabanlı `Modal` ve `Drawer`
- görünür `:focus-visible` sistemi

Tüketim:

```tsx
import "@29harf/ui/styles.css";
import { Button, Header, ProductCard } from "@29harf/ui";
```

Storefront galeri yolu: `/ui-kit`.

Güncel rakip inceleme notları `REFERANSLAR.md` dosyasındadır; hiçbir rakip logo/marka varlığı pakete dahil edilmez.
