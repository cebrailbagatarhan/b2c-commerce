import { brand } from "@29harf/ui/brand";

/** Pure SEO helpers (no Next.js imports) so they can be unit-tested with node --test. */

export type EnvLike = Record<string, string | undefined>;

/** Indexing is OFF unless STOREFRONT_INDEXING is exactly "enabled". */
export function indexingEnabled(env: EnvLike = process.env): boolean {
  return (env.STOREFRONT_INDEXING ?? "").trim().toLowerCase() === "enabled";
}

/** Absolute site origin without trailing slash, or null when missing/invalid. */
export function siteUrl(env: EnvLike = process.env): string | null {
  const raw = (env.STOREFRONT_SITE_URL ?? "").trim();
  if (!raw) return null;
  try {
    const url = new URL(raw);
    if (url.protocol !== "https:" && url.protocol !== "http:") return null;
    return url.origin;
  } catch {
    return null;
  }
}

/** Absolute canonical URL for a site-relative path. Query/hash are never kept. */
export function canonicalUrl(path: string, env: EnvLike = process.env): string | null {
  const base = siteUrl(env);
  if (!base) return null;
  const clean = path.split(/[?#]/)[0] || "/";
  const normalized = clean.startsWith("/") ? clean : "/" + clean;
  return base + (normalized === "/" ? "" : normalized.replace(/\/+$/, ""));
}

/** Percent-encodes a slug exactly once (route params may arrive encoded or decoded). */
export function encodeSlug(slug: string): string {
  let decoded = slug;
  try { decoded = decodeURIComponent(slug); } catch { /* keep as is */ }
  return encodeURIComponent(decoded);
}

/** Canonical URL for `/<section>/<slug>`; the single place that encodes slugs for canonicals and the sitemap. */
export function slugCanonicalUrl(section: string, slug: string, env: EnvLike = process.env): string | null {
  return canonicalUrl(`/${section}/${encodeSlug(slug)}`, env);
}

/** Absolute URL for an asset path or URL; relative paths resolve against the site origin. */
export function absoluteUrl(value: string | null | undefined, env: EnvLike = process.env): string | undefined {
  if (!value) return undefined;
  if (/^https?:\/\//i.test(value)) return value;
  const base = siteUrl(env);
  return base ? base + (value.startsWith("/") ? value : "/" + value) : undefined;
}

export const PRIVATE_PATHS = [
  "/hesabim",
  "/hesap",
  "/sepet",
  "/odeme",
  "/siparis-takip",
  "/api",
  "/ui-kit",
  "/karsilastir",
  "/arama",
] as const;

export function robotsRules(env: EnvLike = process.env) {
  if (!indexingEnabled(env)) {
    return { rules: [{ userAgent: "*", disallow: ["/"] }] };
  }
  const base = siteUrl(env);
  return {
    rules: [{ userAgent: "*", allow: ["/"], disallow: [...PRIVATE_PATHS] }],
    ...(base ? { sitemap: base + "/sitemap.xml" } : {}),
  };
}

/** Metadata `robots` value: noindex everywhere unless indexing is enabled. */
export function robotsMeta(env: EnvLike = process.env) {
  return indexingEnabled(env) ? { index: true, follow: true } : { index: false, follow: false };
}

export function truncate(text: string | null | undefined, max = 160): string {
  const flat = (text ?? "").replace(/\s+/g, " ").trim();
  if (flat.length <= max) return flat;
  return flat.slice(0, max - 1).trimEnd() + "…";
}

/** Like truncate, but cuts at a word boundary when one exists in the last third of the limit. */
export function truncateWords(text: string | null | undefined, max: number): string {
  const flat = (text ?? "").replace(/\s+/g, " ").trim();
  if (flat.length <= max) return flat;
  const cut = flat.slice(0, max - 1);
  const space = cut.lastIndexOf(" ");
  const base = space >= (max * 2) / 3 ? cut.slice(0, space) : cut;
  return base.replace(/[\s,;:.\-–—]+$/, "") + "…";
}

/** The root layout appends " | <brand name>"; the whole <title> stays within 60 characters. */
export const TITLE_SUFFIX = ` | ${brand.name}`;
export const TITLE_MAX = 60;
export const DESCRIPTION_MIN = 50;
export const DESCRIPTION_MAX = 160;

/** Page title without the site suffix, short enough that "title | <brand name>" is at most 60 characters. */
export function metaTitle(name: string): string {
  return truncateWords(name, TITLE_MAX - TITLE_SUFFIX.length);
}

/**
 * Meta description of 50-160 characters. Short or missing source text is extended with the given
 * natural-language fallback sentence instead of padding, so snippets never read as truncated filler.
 */
export function metaDescription(text: string | null | undefined, fallback: string): string {
  const flat = (text ?? "").replace(/\s+/g, " ").trim();
  if (flat.length >= DESCRIPTION_MIN) return truncateWords(flat, DESCRIPTION_MAX);
  const joined = flat ? `${flat.replace(/[.\s]+$/, "")}. ${fallback}` : fallback;
  return truncateWords(joined, DESCRIPTION_MAX);
}

/** CSP nonce from a Content-Security-Policy header value (script-src 'nonce-...'), or undefined. */
export function nonceFromCsp(header: string | null | undefined): string | undefined {
  const match = /'nonce-([A-Za-z0-9+/=_-]+)'/.exec(header ?? "");
  return match?.[1];
}

/**
 * Indexing rule for category listings (documented in docs/gpt-5.6/N20_SEO_ERISILEBILIRLIK.md).
 * - The canonical is always the clean category URL, plus `page=N` for page 2 and later. Tracking and
 *   every filter/sort parameter are dropped, so filtered views consolidate into the category.
 * - A view with one filter (brand, price bound or attribute) and no sort stays indexable.
 * - Two or more filters, or any sort order, is noindex,follow: the combinations are endless and thin.
 */
const LISTING_FILTER_KEYS = ["brand", "minPrice", "maxPrice", "attribute"] as const;

export function listingFilterCount(params: Record<string, string | string[] | undefined>): number {
  let count = 0;
  for (const key of LISTING_FILTER_KEYS) {
    const value = params[key];
    const values = Array.isArray(value) ? value : [value];
    count += values.filter((item) => (item ?? "").trim() !== "").length;
  }
  return count;
}

export function listingRobots(params: Record<string, string | string[] | undefined>, env: EnvLike = process.env) {
  const sorted = [params.sort].flat().some((item) => (item ?? "").trim() !== "");
  if (!indexingEnabled(env) || sorted || listingFilterCount(params) > 1) return { index: false, follow: true };
  return robotsMeta(env);
}

export function listingPage(value: string | string[] | undefined): number {
  const raw = Array.isArray(value) ? value[0] : value;
  return Math.max(0, Number.parseInt(raw ?? "0", 10) || 0);
}

/** Canonical for a listing: the clean slug URL, with only the page number kept (page 0 is the clean URL). */
export function listingCanonicalUrl(section: string, slug: string, page: number, env: EnvLike = process.env): string | null {
  const base = slugCanonicalUrl(section, slug, env);
  return base && page > 0 ? `${base}?page=${page}` : base;
}

/** Serialize JSON-LD so it can never terminate the surrounding <script> element. */
export function jsonLdString(data: unknown): string {
  return JSON.stringify(data)
    .replace(/</g, "\\u003c")
    .replace(/>/g, "\\u003e")
    .replace(/&/g, "\\u0026")
    .split(String.fromCharCode(0x2028)).join("\\u2028")
    .split(String.fromCharCode(0x2029)).join("\\u2029");
}

export type SeoVariant = { skuCode: string; barcode?: string | null; priceMinor: number; stockQuantity?: number | null };
export type SeoProduct = {
  slug: string;
  name: string;
  shortDescription?: string | null;
  brand?: string | null;
  imageUrls: string[];
  variants: SeoVariant[];
};

const GTIN = /^(\d{8}|\d{12}|\d{13}|\d{14})$/;

/** Real, server-computed rating of published verified reviews; absent unless count > 0. */
export type SeoRating = { average: number; count: number };

/** Product JSON-LD from real catalog data only: aggregateRating solely from counted reviews, no invented stock. */
export function productJsonLd(product: SeoProduct, env: EnvLike = process.env, rating: SeoRating | null = null) {
  const url = canonicalUrl("/urun/" + product.slug, env);
  const offers = product.variants
    .filter((variant) => variant.priceMinor > 0)
    .map((variant) => ({
      "@type": "Offer",
      sku: variant.skuCode,
      price: (variant.priceMinor / 100).toFixed(2),
      priceCurrency: "TRY",
      availability: (variant.stockQuantity ?? 0) > 0 ? "https://schema.org/InStock" : "https://schema.org/OutOfStock",
      ...(url ? { url } : {}),
    }));
  const first = product.variants[0];
  const barcode = first?.barcode?.trim();
  return {
    "@context": "https://schema.org",
    "@type": "Product",
    name: product.name,
    ...(product.shortDescription ? { description: truncate(product.shortDescription, 500) } : {}),
    ...(first ? { sku: first.skuCode } : {}),
    ...(barcode && GTIN.test(barcode) ? { gtin: barcode } : {}),
    ...(product.brand ? { brand: { "@type": "Brand", name: product.brand } } : {}),
    ...(product.imageUrls.length ? { image: product.imageUrls } : {}),
    ...(url ? { url } : {}),
    ...(offers.length ? { offers: offers.length === 1 ? offers[0] : offers } : {}),
    ...(rating && rating.count > 0 && Number.isFinite(rating.average) && rating.average >= 1 && rating.average <= 5
      ? { aggregateRating: { "@type": "AggregateRating", ratingValue: rating.average.toFixed(1), reviewCount: rating.count, bestRating: "5", worstRating: "1" } }
      : {}),
  };
}

export function breadcrumbJsonLd(items: { name: string; path: string }[], env: EnvLike = process.env) {
  const entries = items
    .map((item) => ({ name: item.name, url: canonicalUrl(item.path, env) }))
    .filter((item): item is { name: string; url: string } => item.url !== null);
  return {
    "@context": "https://schema.org",
    "@type": "BreadcrumbList",
    itemListElement: entries.map((item, index) => ({
      "@type": "ListItem",
      position: index + 1,
      name: item.name,
      item: item.url,
    })),
  };
}

/** Public path of the brand mark (generated by app/marka/logo/route.ts from the brand initials). */
export const LOGO_PATH = "/marka/logo";

export function organizationJsonLd(env: EnvLike = process.env) {
  const url = siteUrl(env);
  return {
    "@context": "https://schema.org",
    "@type": "Organization",
    name: brand.name,
    ...(url ? { url, logo: url + LOGO_PATH } : {}),
  };
}

export function websiteJsonLd(env: EnvLike = process.env) {
  const url = siteUrl(env);
  return {
    "@context": "https://schema.org",
    "@type": "WebSite",
    name: brand.name,
    ...(url
      ? {
          url,
          potentialAction: {
            "@type": "SearchAction",
            target: { "@type": "EntryPoint", urlTemplate: url + "/arama?q={search_term_string}" },
            "query-input": "required name=search_term_string",
          },
        }
      : {}),
  };
}

export type SitemapSource = {
  categories: { slug: string; updatedAt?: string | null }[];
  products: { slug: string; updatedAt?: string | null }[];
  campaigns: { slug: string }[];
};

export function sitemapEntries(source: SitemapSource, env: EnvLike = process.env) {
  const entry = (path: string, lastModified?: string | null) => {
    const url = canonicalUrl(path, env);
    return url ? [{ url, ...(lastModified ? { lastModified: new Date(lastModified) } : {}) }] : [];
  };
  return [
    ...entry("/"),
    ...entry("/firsatlar"),
    ...entry("/yardim"),
    ...source.categories.flatMap((c) => entry("/kategori/" + encodeSlug(c.slug), c.updatedAt)),
    ...source.products.flatMap((p) => entry("/urun/" + encodeSlug(p.slug), p.updatedAt)),
    ...source.campaigns.flatMap((c) => entry("/firsatlar/" + encodeSlug(c.slug))),
  ];
}
