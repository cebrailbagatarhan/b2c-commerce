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

export function organizationJsonLd(env: EnvLike = process.env) {
  const url = siteUrl(env);
  return { "@context": "https://schema.org", "@type": "Organization", name: "29 Harf AVM", ...(url ? { url } : {}) };
}

export function websiteJsonLd(env: EnvLike = process.env) {
  const url = siteUrl(env);
  return {
    "@context": "https://schema.org",
    "@type": "WebSite",
    name: "29 Harf AVM",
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
