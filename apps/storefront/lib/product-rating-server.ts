import type { ProductRating } from "./product-review-data";

/**
 * Server-side ratings for product cards (first paint with stars, no client round trip).
 *
 * `loadProductRatings` is called while a list page renders. It uses the batched, public
 * `GET /api/v1/catalog/ratings` endpoint (48 slugs per request), keeps results in a short in-process cache,
 * and never throws: when the API is slow or down the affected slugs are simply absent from the result and
 * the card falls back to the client-side lookup. A slug that maps to `null` is KNOWN to have no counted
 * review (no stars); an absent slug is unknown.
 */
export type RatingLookup = Record<string, ProductRating | null>;

export const RATINGS_BATCH_SIZE = 48;
const MAX_CACHE_ENTRIES = 2000;
const DEFAULT_TTL_SECONDS = 30;
const FETCH_TIMEOUT_MS = 1500;

type Fetcher = (slugs: string[]) => Promise<ProductRating[]>;
type Entry = { at: number; value: ProductRating | null };

export function createRatingLoader(fetchBatch: Fetcher, ttlMs: () => number, now: () => number = Date.now) {
  const cache = new Map<string, Entry>();

  function remember(slug: string, value: ProductRating | null) {
    if (cache.size >= MAX_CACHE_ENTRIES) {
      const oldest = cache.keys().next().value;
      if (oldest !== undefined) cache.delete(oldest);
    }
    cache.delete(slug);
    cache.set(slug, { at: now(), value });
  }

  return async function load(slugs: readonly string[]): Promise<RatingLookup> {
    const result: RatingLookup = {};
    const missing: string[] = [];
    const ttl = ttlMs();
    for (const slug of new Set(slugs.filter((value) => typeof value === "string" && value.length > 0))) {
      const hit = ttl > 0 ? cache.get(slug) : undefined;
      if (hit && now() - hit.at < ttl) result[slug] = hit.value;
      else missing.push(slug);
    }
    const chunks: string[][] = [];
    for (let index = 0; index < missing.length; index += RATINGS_BATCH_SIZE) {
      chunks.push(missing.slice(index, index + RATINGS_BATCH_SIZE));
    }
    await Promise.all(chunks.map(async (chunk) => {
      try {
        const found = new Map<string, ProductRating>();
        for (const item of await fetchBatch(chunk)) {
          if (item && typeof item.slug === "string" && item.count > 0 && Number.isFinite(item.average)) {
            found.set(item.slug, item);
          }
        }
        for (const slug of chunk) {
          const value = found.get(slug) ?? null;
          result[slug] = value;
          if (ttl > 0) remember(slug, value);
        }
      } catch {
        // Unknown, not "no rating": the client fallback decides.
      }
    }));
    return result;
  };
}

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

function ttlMs() {
  const configured = Number(process.env.STOREFRONT_RATINGS_CACHE_SECONDS);
  const seconds = Number.isFinite(configured) && configured >= 0 ? configured : DEFAULT_TTL_SECONDS;
  return seconds * 1000;
}

async function fetchRatings(slugs: string[]): Promise<ProductRating[]> {
  const response = await fetch(
    `${apiBase()}/api/v1/catalog/ratings?slugs=${slugs.map(encodeURIComponent).join(",")}`,
    { headers: { Accept: "application/json" }, cache: "no-store", signal: AbortSignal.timeout(FETCH_TIMEOUT_MS) },
  );
  if (!response.ok) throw new Error(`ratings ${response.status}`);
  const body = (await response.json()) as { items?: ProductRating[] };
  return Array.isArray(body.items) ? body.items : [];
}

const defaultLoader = createRatingLoader(fetchRatings, ttlMs);

/** Ratings for API-backed products on a list page. Demo/fixture products are skipped. */
export async function loadProductRatings(
  products: ReadonlyArray<{ slug: string; source?: string }>,
): Promise<RatingLookup> {
  const slugs = products.filter((product) => product.source === "api").map((product) => product.slug);
  if (slugs.length === 0) return {};
  return defaultLoader(slugs);
}
