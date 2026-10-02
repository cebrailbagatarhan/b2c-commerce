# UI

Storefront ve admin tarafından paylaşılacak 29 Harf React tasarım sistemi.

## Marka kararı

27 Eylül 2026'da şirket tarafından paylaşılan 1536×591 PNG, `src/brand-mark.ts` içinde orijinal baytlarıyla bulunur. `BrandLogo` görselin işaret içeren sol karesini CSS ile gösterir; kaynak görsel değiştirilmez. Siyah kaynak zemin korunur. Storefront ve admin aynı bileşeni kullanır.

Renklerin tek kaynağı `src/tokens.css`: logodan türetilen mavi `#419CDB`, mor `#5050DB`, magenta `#B820CF`; okunaklı buton/metin için koyu mor `#5140B8` ve vurgu `#8E279C`. Bunlar resmî Pantone değerleri iddiası taşımaz. Açık logo mavisi üzerinde küçük beyaz metin kullanılmaz; hero daha koyu bir geçiş kullanır. Başarı yeşili ve hata kırmızısı anlamlarını korur. Kontrast testi renkleri sabit eski değerlerden değil tarayıcıda uygulanmış CSS token'larından okur.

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
