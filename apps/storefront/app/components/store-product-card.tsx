import { ProductCard } from "@29harf/ui";
import { ProductPhoto } from "@/app/components/product-photo";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";
import { FavoriteButton } from "@/app/components/favorite-button";

import { CompareButton } from "./comparison-selection";

function ProductMedia({ product }: { product: DemoProduct }) {
  return <ProductPhoto src={product.imageUrl} alt={product.imageAlt ?? product.name} className="store-product-image" />;
}

export function StoreProductCard({ product }: { product: DemoProduct }) {
  return (
    <div className="comparable-product"><ProductCard
      brand={product.brand}
      title={product.name}
      price={formatDemoPrice(product.priceMinor)}
      badge={product.source === "api" ? undefined : "Demo"}
      href={`/urun/${product.slug}`}
      ctaLabel="Ürünü incele"
      media={<ProductMedia product={product} />}
      favoriteControl={<FavoriteButton slug={product.slug} compact />}
    /><CompareButton product={product} /></div>
  );
}
