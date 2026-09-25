import { ProductCard } from "@29harf/ui";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";

export function StoreProductCard({ product }: { product: DemoProduct }) {
  return (
    <ProductCard
      brand={product.brand}
      title={product.name}
      price={formatDemoPrice(product.priceMinor)}
      badge="Demo fiyat"
      href={`/urun/${product.slug}`}
      ctaLabel="Ürünü incele"
      media={<DemoProductVisual kind={product.visual} tone={product.tone} compact />}
    />
  );
}
