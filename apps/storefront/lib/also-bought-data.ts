import { normalizeAlsoBought, type AlsoBoughtItem } from "@/lib/also-bought";

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

/** Co-purchase products for a product page. Never throws; any failure means "show nothing". */
export async function loadAlsoBought(slug: string, exclude: readonly string[] = []): Promise<AlsoBoughtItem[]> {
  try {
    const response = await fetch(
      `${apiBase()}/api/v1/catalog/products/${encodeURIComponent(slug)}/also-bought`,
      { headers: { Accept: "application/json" }, cache: "no-store", signal: AbortSignal.timeout(2500) },
    );
    if (!response.ok) return [];
    return normalizeAlsoBought(await response.json(), slug, exclude);
  } catch {
    return [];
  }
}
