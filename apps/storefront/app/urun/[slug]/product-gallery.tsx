"use client";

import { useState } from "react";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import type { DemoProduct } from "@/lib/demo-catalog";

type GalleryItem =
  | { kind: "image"; url?: string; altText?: string }
  | { kind: "video"; url: string };

function Visual({ product, item }: { product: DemoProduct; item: GalleryItem }) {
  if (item.kind === "video") {
    return (
      <video
        className="product-api-video"
        src={item.url}
        controls
        playsInline
        preload="metadata"
        aria-label={`${product.name} ürün videosu`}
      />
    );
  }
  if (item.url) {
    return <img className="product-api-image" src={item.url} alt={item.altText ?? product.name} />;
  }
  return <DemoProductVisual kind={product.visual} tone={product.tone} />;
}

export function ProductGallery({ product }: { product: DemoProduct }) {
  const imageItems: GalleryItem[] = product.images?.length
    ? product.images.slice(0, 3).map((image) => ({ kind: "image" as const, ...image }))
    : product.imageUrl
      ? [{ kind: "image" as const, url: product.imageUrl, altText: product.imageAlt }]
      : [
          { kind: "image" as const },
          { kind: "image" as const },
          { kind: "image" as const },
        ];
  const items: GalleryItem[] = product.videoUrl
    ? [...imageItems, { kind: "video", url: product.videoUrl }]
    : imageItems;
  const [selected, setSelected] = useState(0);
  const active = items[Math.min(selected, items.length - 1)];

  return (
    <div className="product-gallery">
      <div className="product-gallery__main">
        <Visual product={product} item={active} />
      </div>
      <div className="product-gallery__thumbs" aria-label="Ürün medya önizlemeleri">
        {items.map((item, index) => (
          <button
            type="button"
            aria-label={item.kind === "video" ? "Ürün videosu" : `Görsel ${index + 1}`}
            aria-pressed={selected === index}
            key={item.kind === "video" ? `video-${item.url}` : item.url ?? index}
            onClick={() => setSelected(index)}
          >
            {item.kind === "video" ? (
              <span className="product-video-thumb">
                <strong>▶</strong>
                <small>Video</small>
              </span>
            ) : (
              <Visual product={product} item={item} />
            )}
          </button>
        ))}
      </div>
    </div>
  );
}
