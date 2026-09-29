import { categoryPhoto } from "@/lib/category-photos";

export function CategoryPhoto({ slug, priority = false, hero = false }: { slug: string; priority?: boolean; hero?: boolean }) {
  const src = hero ? "/images/categories/home-desk.webp" : categoryPhoto(slug);
  if (!src) return <span className="category-photo-empty" aria-hidden="true">29</span>;
  return <img className="category-photo" src={src} alt="" width={hero ? 1280 : 640} height={hero ? 853 : 427} loading={priority ? "eager" : "lazy"} fetchPriority={priority ? "high" : "auto"} decoding="async" />;
}
