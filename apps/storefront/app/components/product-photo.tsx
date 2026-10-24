"use client";

import { brand } from "@29harf/ui/brand";
import { useState } from "react";

export function ProductPhoto({ src, alt, className, eager = false }: { src?: string; alt: string; className?: string; eager?: boolean }) {
  const [failed, setFailed] = useState<string | null>(null);
  if (!src || failed === src) return <div className="product-photo-missing"><span>{brand.name}</span><small>Ürün fotoğrafı hazırlanıyor</small></div>;
  return <img className={className} src={src} alt={alt} loading={eager ? "eager" : "lazy"} decoding="async" onError={() => setFailed(src)} />;
}
