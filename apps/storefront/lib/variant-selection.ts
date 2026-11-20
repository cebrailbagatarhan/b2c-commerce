export type SelectableVariant = {
  skuCode: string;
  stockQuantity: number;
};

/**
 * Picks the initial variant SKU on the product detail page.
 * If `?sku=` matches one of the product's active variants (exact match first, then
 * case-insensitive fallback), that variant is selected even when out of stock so a
 * shared link or feed link opens the exact variant requested. Otherwise the first
 * in-stock variant is preferred, falling back to the first variant or product SKU.
 */
export function resolveInitialVariantSku(
  variants: readonly SelectableVariant[],
  fallbackSku?: string,
  requestedSku?: string | null,
): string | undefined {
  const wanted = typeof requestedSku === "string" ? requestedSku.trim() : "";
  if (wanted && variants.length > 0) {
    const exact = variants.find((v) => v.skuCode === wanted);
    if (exact) return exact.skuCode;
    const lowered = wanted.toLocaleLowerCase("tr-TR");
    const insensitive = variants.find((v) => v.skuCode.toLocaleLowerCase("tr-TR") === lowered);
    if (insensitive) return insensitive.skuCode;
  }
  return variants.find((v) => v.stockQuantity >= 1)?.skuCode ?? variants[0]?.skuCode ?? fallbackSku;
}

/**
 * Builds the product URL query string reflecting the currently selected variant on
 * multi-variant products, while preserving any other existing query parameters.
 */
export function buildVariantUrl(
  pathname: string,
  currentSearch: string,
  selectedSku: string | undefined,
  variantCount: number,
): string {
  const params = new URLSearchParams(currentSearch.startsWith("?") ? currentSearch.slice(1) : currentSearch);
  if (variantCount > 1 && selectedSku && selectedSku.trim()) {
    params.set("sku", selectedSku.trim());
  } else {
    params.delete("sku");
  }
  const query = params.toString();
  return query ? `${pathname}?${query}` : pathname;
}
