# UI

Storefront ve admin tarafından paylaşılacak 29 Harf React tasarım sistemi.

## Marka kararı

29 Harf markası `BrandLogo` bileşenindedir. Onaylı kurumsal B2C logo sağlanana kadar geçici 29 Harf AVM yazı markası kullanılır.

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
