import { categoryPhoto } from "@/lib/category-photos";
import type { EditorialImage } from "@/lib/editorial";

export function CategoryPhoto({ slug, priority = false, hero = false, image }: { slug: string; priority?: boolean; hero?: boolean; image?: EditorialImage }) {
  const src = image?.assetId ? `/api/editorial-assets/${image.assetId}` : hero ? "/images/categories/home-desk.webp" : categoryPhoto(slug);
  if (!src) return <span className="category-photo-empty" aria-hidden="true">29</span>;
  return <img className="category-photo" src={src} alt={image?.assetId ? image.alt : ""} style={image?.assetId ? {objectPosition:`${image.x}% ${image.y}%`} : undefined} width={hero ? 1280 : 640} height={hero ? 853 : 427} loading={priority ? "eager" : "lazy"} fetchPriority={priority ? "high" : "auto"} decoding="async" />;
}
