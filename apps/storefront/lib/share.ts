/** Pure helpers for the product share row. No tracking parameters are ever added. */

/** Prefer the configured canonical URL; otherwise rebuild from the current origin and path. */
export function buildShareUrl(input: { canonical?: string | null; origin?: string | null; path: string }): string {
  const path = input.path.split(/[?#]/)[0] || "/";
  if (input.canonical) {
    try {
      const url = new URL(input.canonical);
      url.search = "";
      url.hash = "";
      return url.toString();
    } catch {
      // fall through to origin + path
    }
  }
  const origin = (input.origin ?? "").replace(/\/+$/, "");
  return origin ? origin + (path.startsWith("/") ? path : `/${path}`) : path;
}

export function whatsappShareHref(title: string, url: string): string {
  return `https://wa.me/?text=${encodeURIComponent(`${title} ${url}`.trim())}`;
}

export function webSharePayload(title: string, url: string): { title: string; url: string } {
  return { title, url };
}
