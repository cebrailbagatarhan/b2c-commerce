import { ProductCard } from "@29harf/ui";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";
import { FavoriteButton } from "@/app/components/favorite-button";

function ProductMedia({ product }: { product: DemoProduct }) {
  if (product.imageUrl) {
    return <img className="store-product-image" src={product.imageUrl} alt={product.imageAlt ?? product.name} />;
  }
  return <DemoProductVisual kind={product.visual} tone={product.tone} compact />;
}

export function StoreProductCard({ product }: { product: DemoProduct }) {
  return (
    <ProductCard
      brand={product.brand}
      title={product.name}
      price={formatDemoPrice(product.priceMinor)}
      badge={product.source === "api" ? "Katalog fiyatı" : "Demo fiyat"}
      href={`/urun/${product.slug}`}
      ctaLabel="Ürünü incele"
      media={<ProductMedia product={product} />}
      favoriteControl={<FavoriteButton slug={product.slug} compact />}
    />
  );
}
