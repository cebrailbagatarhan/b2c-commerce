import { catalogQuality } from "./catalog-export";

/** The filter set shared by the product list, the SKU review list, saved filters and the export. */
export type CatalogFilters = { q: string; source: string; publication: string; category: string; quality: string };
export const noCatalogFilters: CatalogFilters = { q: "", source: "ALL", publication: "ALL", category: "", quality: "ALL" };

export type SavedFilter = {
  id: number; name: string; shared: boolean; mine: boolean; ownerLabel: string | null;
  filters: Partial<CatalogFilters>; version: number; updatedAt: string; editable: boolean;
};

export type SkuRow = {
  skuId: number; productId: number; productName: string; productSlug: string;
  productSource: "ERP" | "ADMIN"; skuSource: "ERP" | "ADMIN"; publicationStatus: string; productActive: boolean;
  brandName: string | null; categoryName: string | null;
  skuCode: string; barcode: string | null; variantKey: string; unit: string;
  publicPrice: number | null; vatRate: number; stockQuantity: number;
  active: boolean; updatedAt: string; options: string | null;
  missingBarcode: boolean; duplicateBarcode: boolean; noStock: boolean;
};
export type SkuPage = { items: SkuRow[]; total: number; page: number; size: number; nextAfter: number | null };

export type RequiredAttribute = { id: number; code: string; name: string; dataType: string };
export type CategoryRequirement = { categoryId: number; categorySlug: string; categoryName: string; attributes: RequiredAttribute[] };
export type MissingAttribute = { id: number; code: string; name: string; requiredByCategory: string };

export const publicationLabel: Record<string, string> = { DRAFT: "Taslak", PUBLISHED: "Yayında", ARCHIVED: "Arşiv" };

/** Narrows an untrusted/stale saved filter to values the lists accept. */
export function toCatalogFilters(source: Partial<CatalogFilters>): CatalogFilters {
  const quality = source.quality ?? "ALL";
  return {
    q: typeof source.q === "string" ? source.q.slice(0, 200) : "",
    source: source.source === "ERP" || source.source === "ADMIN" ? source.source : "ALL",
    publication: ["DRAFT", "PUBLISHED", "ARCHIVED"].includes(source.publication ?? "") ? source.publication! : "ALL",
    category: typeof source.category === "string" ? source.category.slice(0, 180) : "",
    quality: quality === "ALL" || Object.hasOwn(catalogQuality, quality) ? quality : "ALL",
  };
}

export function filterParams(filters: CatalogFilters): URLSearchParams {
  return new URLSearchParams({ q: filters.q, source: filters.source, publication: filters.publication, category: filters.category, quality: filters.quality });
}

export function sameFilters(a: CatalogFilters, b: CatalogFilters) {
  return a.q === b.q && a.source === b.source && a.publication === b.publication && a.category === b.category && a.quality === b.quality;
}

/** The file name the server chose (RFC 6266 filename*, then filename), or a safe fallback. */
export function downloadName(disposition: string | null, fallback: string): string {
  if (!disposition) return fallback;
  const star = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
  if (star) { try { return decodeURIComponent(star[1]); } catch { /* fall through */ } }
  const plain = /filename="?([^";]+)"?/i.exec(disposition);
  return plain ? plain[1] : fallback;
}
