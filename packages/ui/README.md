# UI

Storefront ve admin tarafından paylaşılacak React tasarım sistemi.

## Marka kararı

Gerçek marka adı henüz kararlaştırılmadı (kullanıcı kararı, 20 Ekim 2026): varsayılan ad **Örnek Mağaza**. Ad, kısa ad ve baş harfler tek yerde, `src/brand.ts` içinde tutulur (`@29harf/ui/brand`); storefront ve admin buradan okur. Ortam değişkenleri ve öncelik sırası: `STORE_BRAND_NAME` (sunucu) > `NEXT_PUBLIC_STORE_BRAND_NAME` (derleme zamanında istemciye gömülür) > varsayılan; kısa ad için `STORE_BRAND_SHORT_NAME`, baş harfler için `STORE_BRAND_INITIALS` (`NEXT_PUBLIC_` karşılıklarıyla). Sunucu ve istemci metni ayrışmasın diye ikisini aynı değere ayarlayın. `BrandLogo` baş harflerden üretilen yalın bir SVG işaret ve kısa adı gösterir; onaylı logo gelince yalnız `brand-logo.tsx` ve `brand-mark.ts` değişir.

Renklerin tek kaynağı `src/tokens.css`: geçici mavi `#419CDB`, mor `#5050DB`, magenta `#B820CF`; okunaklı buton/metin için koyu mor `#5140B8` ve vurgu `#8E279C`. Bunlar resmî Pantone değerleri iddiası taşımaz. Açık logo mavisi üzerinde küçük beyaz metin kullanılmaz; hero daha koyu bir geçiş kullanır. Başarı yeşili ve hata kırmızısı anlamlarını korur. Kontrast testi renkleri sabit eski değerlerden değil tarayıcıda uygulanmış CSS token'larından okur.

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
