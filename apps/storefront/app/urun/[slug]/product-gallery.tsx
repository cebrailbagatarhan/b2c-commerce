"use client";

import { useState } from "react";
import { DemoProductVisual } from "@/app/components/demo-product-visual";
import type { DemoProduct } from "@/lib/demo-catalog";

type GalleryImage = { url?: string; altText?: string };

function Visual({ product, image }: { product: DemoProduct; image?: GalleryImage }) {
  if (image?.url) {
    return <img className="product-api-image" src={image.url} alt={image.altText ?? product.name} />;
  }
  return <DemoProductVisual kind={product.visual} tone={product.tone} />;
}

export function ProductGallery({ product }: { product: DemoProduct }) {
  const images: GalleryImage[] = product.images?.length
    ? product.images
    : product.imageUrl
      ? [{ url: product.imageUrl, altText: product.imageAlt }]
      : [{}, {}, {}];
  const [selected, setSelected] = useState(0);
  const active = images[Math.min(selected, images.length - 1)];

  return (
    <div className="product-gallery">
      <div className="product-gallery__main">
        <Visual product={product} image={active} />
      </div>
      <div className="product-gallery__thumbs" aria-label="Ürün görsel önizlemeleri">
        {images.slice(0, 6).map((image, index) => (
          <button
            type="button"
            aria-label={`Görsel ${index + 1}`}
            aria-pressed={selected === index}
            key={image.url ?? index}
            onClick={() => setSelected(index)}
          >
            <Visual product={product} image={image} />
          </button>
        ))}
      </div>
    </div>
  );
}
