// Pure helpers for the field web-vitals reporter (N20). No DOM or network access here so they can be
// unit-tested with node --test. The reporter component wires them to the web-vitals package.
//
// Privacy contract: a report contains only the metric name, its value, Google's rating, a route
// TEMPLATE (never the real URL, query string or slugs), a coarse device class and the navigation type.
// No cookie, identifier, user agent or IP is sent or stored by this feature.

export type VitalName = "LCP" | "INP" | "CLS" | "TTFB" | "FCP";
export type Device = "mobile" | "desktop";

export type VitalSample = {
  name: VitalName;
  value: number;
  rating: "good" | "needs-improvement" | "poor";
  route: string;
  navigationType: string;
};

export type VitalBatch = { device: Device; samples: VitalSample[] };

/** Default share of page views that report. Deliberately low; override with STOREFRONT_VITALS_SAMPLE_RATE. */
export const DEFAULT_SAMPLE_RATE = 0.05;
export const MAX_SAMPLES_PER_BATCH = 8;
export const BEACON_PATH = "/api/telemetry/web-vitals";

const NAVIGATION_TYPES = new Set(["navigate", "reload", "back-forward", "back-forward-cache", "prerender", "restore", "soft-navigation"]);
const RATINGS = new Set(["good", "needs-improvement", "poor"]);
const NAMES = new Set<string>(["LCP", "INP", "CLS", "TTFB", "FCP"]);

// Must stay in sync with WebVitalsRules.ROUTES in commerce-api (the API rejects anything else).
const ROUTE_PATTERNS: Array<[RegExp, string]> = [
  [/^\/$/, "/"],
  [/^\/kategori\/[^/]+$/, "/kategori/[slug]"],
  [/^\/urun\/[^/]+$/, "/urun/[slug]"],
  [/^\/arama$/, "/arama"],
  [/^\/firsatlar$/, "/firsatlar"],
  [/^\/firsatlar\/[^/]+$/, "/firsatlar/[slug]"],
  [/^\/karsilastir$/, "/karsilastir"],
  [/^\/sepet$/, "/sepet"],
  [/^\/odeme$/, "/odeme"],
  [/^\/odeme\/sonuc$/, "/odeme/sonuc"],
  [/^\/hesabim$/, "/hesabim"],
  [/^\/hesabim\/siparis\/[^/]+$/, "/hesabim/siparis/[orderKey]"],
  [/^\/hesap\/giris$/, "/hesap/giris"],
  [/^\/siparis-takip$/, "/siparis-takip"],
  [/^\/yardim$/, "/yardim"],
  [/^\/k$/, "/k"],
];

/**
 * Maps a pathname (no query or hash) to its route template, or null for pages that are not reported
 * (iade, demo ödeme, dogrulama sayfalari, bilinmeyen yollar). A trailing slash is ignored.
 */
export function routeTemplate(pathname: string): string | null {
  const clean = pathname.length > 1 ? pathname.replace(/\/+$/, "") : pathname;
  for (const [pattern, template] of ROUTE_PATTERNS) {
    if (pattern.test(clean)) return template;
  }
  return null;
}

/** Invalid or missing values fall back to the default; out-of-range values are clamped to 0..1. */
export function parseSampleRate(raw: string | undefined | null): number {
  if (raw === undefined || raw === null || raw.trim() === "") return DEFAULT_SAMPLE_RATE;
  const value = Number(raw);
  if (!Number.isFinite(value)) return DEFAULT_SAMPLE_RATE;
  return Math.min(1, Math.max(0, value));
}

/** One decision per page load. random() is injected for tests. */
export function shouldSample(rate: number, random: () => number): boolean {
  return rate > 0 && random() < rate;
}

type NavigatorPrivacy = { doNotTrack?: string | null; globalPrivacyControl?: boolean };

/**
 * The storefront has no cookie/analytics consent banner (nothing identifying is collected), so the only
 * signals honoured are the browser's own opt-outs: Do Not Track and Global Privacy Control.
 */
export function privacyOptOut(nav: NavigatorPrivacy | undefined): boolean {
  if (!nav) return false;
  return nav.doNotTrack === "1" || nav.doNotTrack === "yes" || nav.globalPrivacyControl === true;
}

export function deviceClass(viewportWidth: number): Device {
  return viewportWidth < 768 ? "mobile" : "desktop";
}

export function roundValue(name: VitalName, value: number): number {
  return name === "CLS" ? Math.round(value * 10000) / 10000 : Math.round(value * 10) / 10;
}

/**
 * Returns a sample only if every field is within the vocabulary the API accepts; anything else is
 * dropped client-side instead of being sent and rejected.
 */
export function makeSample(
  metric: { name: string; value: number; rating: string; navigationType?: string },
  route: string | null,
): VitalSample | null {
  if (!route || !NAMES.has(metric.name) || !RATINGS.has(metric.rating)) return null;
  if (!Number.isFinite(metric.value) || metric.value < 0) return null;
  const navigationType = metric.navigationType && NAVIGATION_TYPES.has(metric.navigationType) ? metric.navigationType : "navigate";
  const name = metric.name as VitalName;
  return { name, value: roundValue(name, metric.value), rating: metric.rating as VitalSample["rating"], route, navigationType };
}

export function buildBatch(device: Device, samples: VitalSample[]): VitalBatch | null {
  const limited = samples.slice(0, MAX_SAMPLES_PER_BATCH);
  return limited.length === 0 ? null : { device, samples: limited };
}
