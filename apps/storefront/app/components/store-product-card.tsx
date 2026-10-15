"use client";

import { ProductCard } from "@29harf/ui";
import { ProductPhoto } from "@/app/components/product-photo";
import { formatDemoPrice, type DemoProduct } from "@/lib/demo-catalog";
import { FavoriteButton } from "@/app/components/favorite-button";

import { CompareButton } from "./comparison-selection";
import { useProductRating } from "@/lib/use-product-rating";
import { cardRatingLabel } from "@/lib/product-review-rules";
import type { RatingLookup } from "@/lib/product-rating-server";

function ProductMedia({ product }: { product: DemoProduct }) {
  return <ProductPhoto src={product.imageUrl} alt={product.imageAlt ?? product.name} className="store-product-image" />;
}

export function StoreProductCard({ product, ratings }: { product: DemoProduct; ratings?: RatingLookup | null }) {
  // Real rating from published verified reviews only; demo products and products without reviews show none.
  const rating = cardRatingLabel(useProductRating(product.slug, product.source === "api", ratings?.[product.slug]));
  return (
    <div className="comparable-product"><ProductCard
      brand={product.brand}
      title={product.name}
      price={formatDemoPrice(product.priceMinor)}
      badge={product.source === "api" ? undefined : "Demo"}
      rating={rating ?? undefined}
      href={`/urun/${product.slug}`}
      ctaLabel="Ürünü incele"
      media={<ProductMedia product={product} />}
      favoriteControl={<FavoriteButton slug={product.slug} compact />}
    /><CompareButton product={product} /></div>
  );
}
