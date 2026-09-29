import { apiGet, summaryToProduct, type ActiveCampaign, type ApiProduct } from "./catalog-data";
import { products as fixtures } from "./demo-catalog";

export type Collection = ActiveCampaign & { phase: "CURRENT" | "UPCOMING" };
export type CollectionPage = { items: Collection[]; page: number; totalItems: number };
export type ComparisonItem = { product: ApiProduct; attributes: { code: string; name: string; value: string }[] };
const fixtureMode = () => process.env.STOREFRONT_CATALOG_SOURCE === "fixture";
export const campaignDate = (value: string) => new Intl.DateTimeFormat("tr-TR", { dateStyle: "medium", timeStyle: "short", timeZone: "Europe/Istanbul" }).format(new Date(value));

function fixtureCollections(): Collection[] {
  const now = Date.now(), day = 86_400_000;
  return [
    { slug: "haftanin-demo-firsatlari", name: "Haftanın demo fırsatları", bannerText: "Masanı yenile, ihtiyaçlarını bir arada keşfet.", targetScope: "CATEGORY", targetKey: "elektronik", startsAt: new Date(now-day).toISOString(), endsAt: new Date(now+4*day).toISOString(), phase: "CURRENT", couponCode: null, discountType: null, discountValue: null },
    { slug: "yakinda-demo-kirtasiye", name: "Yakında: demo kırtasiye seçkisi", bannerText: "Yeni haftaya hazırlık", targetScope: "CATEGORY", targetKey: "kirtasiye", startsAt: new Date(now+2*day).toISOString(), endsAt: new Date(now+6*day).toISOString(), phase: "UPCOMING", couponCode: null, discountType: null, discountValue: null },
  ];
}

export async function loadCollections(phase: "CURRENT" | "UPCOMING", page: number): Promise<CollectionPage> {
  if (fixtureMode()) { const all = fixtureCollections().filter(c => c.phase === phase); return { items: page === 0 ? all : [], totalItems: all.length, page }; }
  return (await apiGet<CollectionPage>(`/api/v1/marketing/collections?phase=${phase}&page=${page}`)) ?? { items: [], page, totalItems: 0 };
}

export async function loadCollection(slug: string, page: number) {
  if (fixtureMode()) {
    const collection = fixtureCollections().find(c => c.slug === slug);
    if (!collection) return null;
    const all = fixtures.filter(p => p.categorySlug === collection.targetKey);
    return { collection, items: all.slice(page*24, (page+1)*24), totalPages: Math.ceil(all.length/24), totalItems: all.length, demo: true };
  }
  const result = await apiGet<{ collection: Collection; products: { items: Parameters<typeof summaryToProduct>[0][]; totalPages: number; totalItems: number } }>(`/api/v1/marketing/collections/${encodeURIComponent(slug)}?page=${page}`);
  return result ? { collection: result.collection, items: result.products.items.map(summaryToProduct), totalPages: result.products.totalPages, totalItems: result.products.totalItems, demo: false } : null;
}

export async function loadComparison(slugs: string[]): Promise<ComparisonItem[] | null> {
  if (fixtureMode()) {
    const products = slugs.map(slug => fixtures.find(p => p.slug === slug));
    if (products.some(p => !p)) return null;
    if (new Set(products.map(p => p!.categorySlug)).size !== 1) throw new Error("category");
    return products.map(p => ({ product: { slug: p!.slug, name: p!.name, description: p!.shortDescription, brand: p!.brand, primaryCategorySlug: p!.categorySlug, images: [], video: null,
      variants: [{ variantKey: "demo", skuCode: p!.slug, barcode: null, publicPrice: p!.priceMinor/100, currency: "TRY", stockQuantity: 0, options: [], images: [] }] },
      attributes: [{ code: "demo-features", name: "Demo özellikler", value: p!.features.join(" · ") }] }));
  }
  const params = new URLSearchParams(); slugs.forEach(slug => params.append("slug", slug));
  return apiGet<ComparisonItem[]>(`/api/v1/catalog/compare?${params}`);
}
export function discoveryPage(value: string | string[] | undefined): number {
  const page = Number(typeof value === "string" ? value : 0);
  return Number.isSafeInteger(page) && page >= 0 && page <= 1000000 ? page : 0;
}
