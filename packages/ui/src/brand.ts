// Single source of truth for the store brand shown to users (storefront and staff panel).
// The real brand name is not decided yet (user decision, 20 Oct 2026): the neutral default below is used
// until STORE_BRAND_NAME / NEXT_PUBLIC_STORE_BRAND_NAME is set. Backend counterpart: store.brand-name
// (env STORE_BRAND_NAME) in services/commerce-api.
//
// Kept free of framework imports and of TypeScript-only runtime syntax so node --test can load it directly.
//
// Precedence, highest first (same order for the short name and the initials):
//   1. STORE_BRAND_NAME              - server runtime (Node and Edge); not visible to browser bundles.
//   2. NEXT_PUBLIC_STORE_BRAND_NAME  - inlined by Next.js at build time, therefore also available in client components.
//   3. DEFAULT_BRAND_NAME
// Browser bundles can only see option 2. To avoid server/client text differences, set both variables to the
// same value (or only the NEXT_PUBLIC_ one before `next build`).

export const DEFAULT_BRAND_NAME = "Örnek Mağaza";

export interface Brand {
  /** Full display name: titles, e-mails, footer, structured data. */
  name: string;
  /** Compact name for tight places (header wordmark). Defaults to the full name. */
  shortName: string;
  /** Up to three letters for the generated brand mark. */
  initials: string;
}

export interface BrandEnv {
  STORE_BRAND_NAME?: string;
  NEXT_PUBLIC_STORE_BRAND_NAME?: string;
  STORE_BRAND_SHORT_NAME?: string;
  NEXT_PUBLIC_STORE_BRAND_SHORT_NAME?: string;
  STORE_BRAND_INITIALS?: string;
  NEXT_PUBLIC_STORE_BRAND_INITIALS?: string;
}

function clean(value: string | undefined): string {
  return typeof value === "string" ? value.replace(/\s+/g, " ").trim() : "";
}

/** First letters of the first two words ("Örnek Mağaza" -> "ÖM"); a single word gives its first two letters. */
export function deriveInitials(name: string): string {
  const words = clean(name).split(" ").filter(Boolean);
  const letters = words.length > 1 ? words.slice(0, 2).map((word) => Array.from(word)[0]).join("") : Array.from(words[0] ?? "").slice(0, 2).join("");
  return letters.toLocaleUpperCase("tr-TR");
}

export function resolveBrand(env: BrandEnv = {}): Brand {
  const name = clean(env.STORE_BRAND_NAME) || clean(env.NEXT_PUBLIC_STORE_BRAND_NAME) || DEFAULT_BRAND_NAME;
  const shortName = clean(env.STORE_BRAND_SHORT_NAME) || clean(env.NEXT_PUBLIC_STORE_BRAND_SHORT_NAME) || name;
  const explicit = clean(env.STORE_BRAND_INITIALS) || clean(env.NEXT_PUBLIC_STORE_BRAND_INITIALS);
  const initials = (explicit ? Array.from(explicit).slice(0, 3).join("").toLocaleUpperCase("tr-TR") : "") || deriveInitials(name) || "M";
  return { name, shortName, initials };
}

// Each variable is referenced literally so Next.js can inline the NEXT_PUBLIC_ ones into browser bundles;
// the wrapper keeps runtimes without a `process` global from throwing.
function read(get: () => string | undefined): string | undefined {
  try {
    return get();
  } catch {
    return undefined;
  }
}

export const brand: Brand = resolveBrand({
  STORE_BRAND_NAME: read(() => process.env.STORE_BRAND_NAME),
  NEXT_PUBLIC_STORE_BRAND_NAME: read(() => process.env.NEXT_PUBLIC_STORE_BRAND_NAME),
  STORE_BRAND_SHORT_NAME: read(() => process.env.STORE_BRAND_SHORT_NAME),
  NEXT_PUBLIC_STORE_BRAND_SHORT_NAME: read(() => process.env.NEXT_PUBLIC_STORE_BRAND_SHORT_NAME),
  STORE_BRAND_INITIALS: read(() => process.env.STORE_BRAND_INITIALS),
  NEXT_PUBLIC_STORE_BRAND_INITIALS: read(() => process.env.NEXT_PUBLIC_STORE_BRAND_INITIALS),
});
