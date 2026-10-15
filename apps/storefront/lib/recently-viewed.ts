/**
 * "Son baktıkların": per-device list of product slugs in localStorage. No server tracking.
 * Pure helpers take a Storage-like object so they can be unit-tested; every access is guarded
 * because storage can be missing or throw (private mode, blocked site data).
 *
 * KVKK: the list never leaves the browser. It is not stored in a cookie, not attached to an account and not sent
 * anywhere as a list of its own; the only network use is the public, anonymous catalog lookup
 * (`GET /api/v1/catalog/products?slugs=a,b`) that fetches current names and prices of those public product slugs.
 * That request carries no identifier, no cookie-based profile and no history beyond the slugs being looked up.
 * "Temizle" removes the key. Nothing here can identify a person.
 */

export const RECENTLY_VIEWED_KEY = "29harf:recently-viewed:v1";
export const RECENTLY_VIEWED_MAX = 20;

const SLUG = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

export type StorageLike = Pick<Storage, "getItem" | "setItem" | "removeItem">;

export function isValidSlug(value: unknown): value is string {
  return typeof value === "string" && value.length <= 220 && SLUG.test(value);
}

export function parseSlugs(raw: string | null | undefined): string[] {
  if (!raw) return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const seen = new Set<string>();
    const out: string[] = [];
    for (const entry of parsed) {
      if (!isValidSlug(entry) || seen.has(entry)) continue;
      seen.add(entry);
      out.push(entry);
      if (out.length >= RECENTLY_VIEWED_MAX) break;
    }
    return out;
  } catch {
    return [];
  }
}

/** Most recent first, deduplicated, capped. */
export function pushSlug(current: string[], slug: string, max = RECENTLY_VIEWED_MAX): string[] {
  if (!isValidSlug(slug)) return current;
  return [slug, ...current.filter((item) => item !== slug)].slice(0, max);
}

export function readRecentlyViewed(storage: StorageLike | null | undefined): string[] {
  try {
    return parseSlugs(storage?.getItem(RECENTLY_VIEWED_KEY));
  } catch {
    return [];
  }
}

export function recordRecentlyViewed(storage: StorageLike | null | undefined, slug: string): string[] {
  const next = pushSlug(readRecentlyViewed(storage), slug);
  try {
    storage?.setItem(RECENTLY_VIEWED_KEY, JSON.stringify(next));
  } catch {
    // Storage full or blocked: the feature simply stays off.
  }
  return next;
}

export function clearRecentlyViewed(storage: StorageLike | null | undefined): void {
  try {
    storage?.removeItem(RECENTLY_VIEWED_KEY);
  } catch {
    // ignore
  }
}

export function browserStorage(): StorageLike | null {
  try {
    return typeof window === "undefined" ? null : window.localStorage;
  } catch {
    return null;
  }
}

/** Slugs to look up for the rail: the stored list without the product currently on screen. */
export function railSlugs(stored: string[], excludeSlug?: string): string[] {
  return stored.filter((slug) => slug !== excludeSlug).slice(0, RECENTLY_VIEWED_MAX);
}

/** The only request this feature makes: a public batch lookup that contains nothing but product slugs. */
export function batchLookupPath(slugs: string[]): string {
  return `/api/v1/catalog/products?slugs=${slugs.filter(isValidSlug).slice(0, RECENTLY_VIEWED_MAX).map(encodeURIComponent).join(",")}`;
}
