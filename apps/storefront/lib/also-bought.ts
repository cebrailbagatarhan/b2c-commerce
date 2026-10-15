/**
 * "Bunu alanlar bunları da aldı": products really bought together in paid orders. The API computes and filters the
 * list (k-anonymity, published, in stock, hidden pairs); this only guards the page against malformed payloads and
 * decides whether a shelf is worth rendering. Nothing is padded: too few products means no shelf at all.
 */

/** Cards shown on the page (the API may return a few more in case some are unusable). */
export const ALSO_BOUGHT_SHOWN = 4;
/** A "shelf" of one card looks like filler, so fewer than this renders nothing. */
export const ALSO_BOUGHT_MIN_SHELF = 2;

export type AlsoBoughtItem = {
  slug: string;
  categorySlug: string;
  brand: string | null;
  name: string;
  description: string | null;
  publicPrice: number;
  currency: "TRY";
  imageUrl: string | null;
  imageAlt: string | null;
};

const SLUG = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

/** `exclude` holds slugs shown elsewhere on the page (curated "Bununla birlikte kullanılır" products). */
export function normalizeAlsoBought(raw: unknown, ownSlug?: string, exclude: readonly string[] = []): AlsoBoughtItem[] {
  if (!Array.isArray(raw)) return [];
  const seen = new Set<string>([...exclude]);
  const out: AlsoBoughtItem[] = [];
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
      categorySlug: typeof item.categorySlug === "string" && item.categorySlug !== "" ? item.categorySlug : "katalog",
      brand: typeof item.brand === "string" ? item.brand : null,
      name: item.name,
      description: typeof item.description === "string" ? item.description : null,
      publicPrice: price,
      currency: "TRY",
      imageUrl: typeof item.imageUrl === "string" ? item.imageUrl : null,
      imageAlt: typeof item.imageAlt === "string" ? item.imageAlt : null,
    });
    if (out.length >= ALSO_BOUGHT_SHOWN) break;
  }
  return out;
}

/** The shelf renders only with enough real products. */
export function shelfItems(items: readonly AlsoBoughtItem[]): AlsoBoughtItem[] {
  return items.length >= ALSO_BOUGHT_MIN_SHELF ? items.slice(0, ALSO_BOUGHT_SHOWN) : [];
}
