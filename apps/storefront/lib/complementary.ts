/**
 * "Bununla birlikte kullanılır": the list is curated by staff and filtered by the API (published,
 * visible, priced). This only guards the page against malformed payloads; nothing is inferred.
 */

export const COMPLEMENTARY_MAX = 12;

export type ComplementaryItem = {
  slug: string;
  brand: string | null;
  name: string;
  publicPrice: number;
  imageUrl: string | null;
  imageAlt: string | null;
};

const SLUG = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

export function normalizeComplementary(raw: unknown, ownSlug?: string): ComplementaryItem[] {
  if (!Array.isArray(raw)) return [];
  const seen = new Set<string>();
  const out: ComplementaryItem[] = [];
  for (const entry of raw) {
    if (!entry || typeof entry !== "object") continue;
    const item = entry as Record<string, unknown>;
    const slug = item.slug;
    const price = Number(item.publicPrice);
    if (typeof slug !== "string" || slug.length > 220 || !SLUG.test(slug) || slug === ownSlug || seen.has(slug)) continue;
    if (typeof item.name !== "string" || item.name.trim() === "" || !Number.isFinite(price) || price < 0) continue;
    seen.add(slug);
    out.push({
      slug,
      brand: typeof item.brand === "string" ? item.brand : null,
      name: item.name,
      publicPrice: price,
      imageUrl: typeof item.imageUrl === "string" ? item.imageUrl : null,
      imageAlt: typeof item.imageAlt === "string" ? item.imageAlt : null,
    });
    if (out.length >= COMPLEMENTARY_MAX) break;
  }
  return out;
}
