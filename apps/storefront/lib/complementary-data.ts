import { normalizeComplementary, type ComplementaryItem } from "@/lib/complementary";

function apiBase() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

/** Curated complementary products for a product page. Never throws; failure means "show nothing". */
export async function loadComplementary(slug: string): Promise<ComplementaryItem[]> {
  try {
    const response = await fetch(
      `${apiBase()}/api/v1/catalog/products/${encodeURIComponent(slug)}/complementary`,
      { headers: { Accept: "application/json" }, cache: "no-store", signal: AbortSignal.timeout(4000) },
    );
    if (!response.ok) return [];
    return normalizeComplementary(await response.json(), slug);
  } catch {
    return [];
  }
}
