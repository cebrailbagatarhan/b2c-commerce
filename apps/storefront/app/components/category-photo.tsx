import { brand } from "@29harf/ui/brand";
import { categoryPhoto } from "@/lib/category-photos";
import type { EditorialImage } from "@/lib/editorial";

const HERO_DESKTOP = "/images/categories/home-desk.webp";
// 828x442 crop of the hero for the stacked mobile layout (full width x 220 px); see scripts/make-hero-variants.mjs.
const HERO_MOBILE = "/images/categories/home-desk-mobile-828.webp";

/**
 * Category/editorial photo. `priority` marks the one above-the-fold LCP image (eager, high fetch
 * priority, synchronous decode); every other photo stays lazy. Explicit width/height plus the
 * fixed-height wrappers in globals.css reserve the space, so the image causes no layout shift.
 */
export function CategoryPhoto({ slug, priority = false, hero = false, image }: { slug: string; priority?: boolean; hero?: boolean; image?: EditorialImage }) {
  const src = image?.assetId ? `/api/editorial-assets/${image.assetId}` : hero ? HERO_DESKTOP : categoryPhoto(slug);
  if (!src) return <span className="category-photo-empty" aria-hidden="true">{brand.initials}</span>;
  const img = <img className="category-photo" src={src} alt={image?.assetId ? image.alt : ""} style={image?.assetId ? {objectPosition:`${image.x}% ${image.y}%`} : undefined} width={hero ? 1280 : 640} height={hero ? 853 : 427} loading={priority ? "eager" : "lazy"} fetchPriority={priority ? "high" : "auto"} decoding={priority ? "sync" : "async"} />;
  // Static hero: a phone-sized, art-directed source instead of the 1280 px desktop file.
  if (hero && !image?.assetId) {
    return <picture><source media="(max-width: 640px)" srcSet={HERO_MOBILE} width={828} height={442} />{img}</picture>;
  }
  return img;
}
