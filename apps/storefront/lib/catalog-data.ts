import { brand } from "@29harf/ui/brand";
import {
  categories as fixtureCategories,
  getCategory as getFixtureCategory,
  getProduct as getFixtureProduct,
  getProductsByCategory as getFixtureProductsByCategory,
  products as fixtureProducts,
  type DemoCategory,
  type DemoProduct,
  type DemoVisualKind,
} from "@/lib/demo-catalog";

export type CatalogSource = "api" | "fixture";

export type ActiveCampaign = {
  slug: string;
  name: string;
  bannerText: string | null;
  targetScope: "ALL" | "CATEGORY" | "PRODUCT";
  targetKey: string | null;
  startsAt: string;
  endsAt: string;
  couponCode: string | null;
  discountType: "PERCENT" | "FIXED" | null;
  discountValue: number | null;
};

type ApiCategory = {
  slug: string;
  name: string;
  parentSlug: string | null;
  productCount: number;
};

type ApiProductSummary = {
  slug: string;
  categorySlug: string;
  brand: string | null;
  name: string;
  description: string | null;
  publicPrice: number;
  currency: "TRY";
  imageUrl: string | null;
  imageAlt: string | null;
};

type ApiPage = {
  items: ApiProductSummary[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
};

type ApiImage = { url: string; altText: string | null; sortOrder: number };
type ApiOption = { attributeCode: string; optionCode: string; label: string };
type ApiVariant = {
  variantKey: string;
  skuCode: string;
  barcode: string | null;
  publicPrice: number | null;
  currency: "TRY";
  stockQuantity: number;
  options: ApiOption[];
  images: ApiImage[];
  saleUnit?: string | null;
  packageQuantity?: number | null;
};

export type ApiProduct = {
  slug: string;
  name: string;
  description: string | null;
  brand: string | null;
  primaryCategorySlug: string | null;
  images: ApiImage[];
  video: { url: string; durationMs: number; width: number; height: number } | null;
  variants: ApiVariant[];
};

const visualFallbacks: Record<string, { visual: DemoVisualKind; tone: string }> = {
  elektronik: { visual: "headphones", tone: "mint" },
  "ev-yasam": { visual: "organizer", tone: "sand" },
  kirtasiye: { visual: "notebook", tone: "peach" },
  "kisisel-bakim": { visual: "dryer", tone: "rose" },
  "anne-cocuk": { visual: "backpack", tone: "sky" },
  "spor-outdoor": { visual: "bottle", tone: "aqua" },
  "bilgisayar-aksesuar": { visual: "keyboard", tone: "ice" },
  "telefon-aksesuar": { visual: "headphones", tone: "mint" },
  mutfak: { visual: "bottle", tone: "sand" },
  ofis: { visual: "organizer", tone: "sage" },
  "canta-seyahat": { visual: "backpack", tone: "sky" },
  "hobi-oyun": { visual: "blocks", tone: "play" },
  kitap: { visual: "notebook", tone: "peach" },
  "pet-shop": { visual: "blocks", tone: "aqua" },
};

function source(): CatalogSource {
  return process.env.STOREFRONT_CATALOG_SOURCE === "fixture" ? "fixture" : "api";
}

function apiBaseUrl() {
  return (
    process.env.COMMERCE_API_SERVER_URL ??
    process.env.COMMERCE_API_BASE_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

export async function apiGet<T>(path: string): Promise<T | null> {
  const response = await fetch(apiBaseUrl() + path, {
    headers: { Accept: "application/json" },
    cache: "no-store",
  });

  if (response.status === 404 || response.status === 204) return null;
  if (!response.ok) {
    throw new Error(`Catalog API ${response.status} for ${path}`);
  }
  return (await response.json()) as T;
}

function publicApiBaseUrl() {
  return (
    process.env.COMMERCE_API_BASE_URL ??
    process.env.COMMERCE_API_SERVER_URL ??
    "http://127.0.0.1:8081"
  ).replace(/\/$/, "");
}

function mediaUrl(value: string | null | undefined) {
  if (!value) return undefined;
  // Uploaded media is served by the same-origin BFF. Container DNS is private
  // and must never become an image/video URL in the customer's browser.
  if (value.startsWith("/api/v1/catalog/media/")) return value;
  if (/^https?:\/\//i.test(value)) return value;
  return publicApiBaseUrl() + (value.startsWith("/") ? value : "/" + value);
}

function fallbackFor(categorySlug: string) {
  return visualFallbacks[categorySlug] ?? { visual: "notebook" as DemoVisualKind, tone: "mint" };
}

function categoryMetadata(category: ApiCategory): DemoCategory {
  const fixture = getFixtureCategory(category.slug);
  const fallback = fallbackFor(category.slug);
  return {
    slug: category.slug,
    name: category.name,
    shortName: fixture?.shortName ?? category.name,
    kicker: fixture?.kicker ?? "Katalog",
    description: fixture?.description ?? `${category.name} kategorisindeki yayınlanmış ürünler.`,
    visual: fixture?.visual ?? fallback.visual,
  };
}

function minor(amount: number) {
  return Math.round(Number(amount) * 100);
}

export function summaryToProduct(product: ApiProductSummary): DemoProduct {
  const fallback = fallbackFor(product.categorySlug);
  return {
    id: product.slug,
    slug: product.slug,
    categorySlug: product.categorySlug,
    brand: product.brand ?? brand.name,
    name: product.name,
    shortDescription: product.description ?? `${brand.name} katalog ürünü.`,
    priceMinor: minor(product.publicPrice),
    currency: "TRY",
    visual: fallback.visual,
    tone: fallback.tone,
    features: [],
    source: "api",
    imageUrl: mediaUrl(product.imageUrl),
    imageAlt: product.imageAlt ?? product.name,
  };
}

function detailToProduct(product: ApiProduct): DemoProduct {
  const categorySlug = product.primaryCategorySlug ?? "katalog";
  const fallback = fallbackFor(categorySlug);
  const pricedVariant = product.variants.find((variant) => variant.publicPrice !== null);
  const features = product.variants
    .flatMap((variant) => variant.options.map((option) => option.label))
    .filter((value, index, all) => all.indexOf(value) === index);

  return {
    id: product.slug,
    slug: product.slug,
    categorySlug,
    brand: product.brand ?? brand.name,
    name: product.name,
    shortDescription: product.description ?? `${brand.name} katalog ürünü.`,
    priceMinor: minor(pricedVariant?.publicPrice ?? 0),
    currency: "TRY",
    visual: fallback.visual,
    tone: fallback.tone,
    features,
    source: "api",
    imageUrl: mediaUrl(product.images[0]?.url),
    imageAlt: product.images[0]?.altText ?? product.name,
    images: product.images.map((image) => ({
      url: mediaUrl(image.url) as string,
      altText: image.altText ?? product.name,
    })),
    videoUrl: mediaUrl(product.video?.url),
    videoDurationMs: product.video?.durationMs,
    stockQuantity: pricedVariant?.stockQuantity,
    skuCode: pricedVariant?.skuCode,
    variants: product.variants.filter(v => v.publicPrice !== null).map(v => ({
      skuCode: v.skuCode, barcode: v.barcode, label: v.options.map(o => o.label).join(" / ") || v.variantKey,
      priceMinor: minor(v.publicPrice!), stockQuantity: v.stockQuantity,
      saleUnit: v.saleUnit ?? null, packageQuantity: v.packageQuantity ?? null,
    })),
  };
}

export async function loadActiveCampaigns(input?: { category?: string; product?: string }) {
  if (source() === "fixture") return [] as ActiveCampaign[];
  const params = new URLSearchParams();
  if (input?.category) params.set("category", input.category);
  if (input?.product) params.set("product", input.product);
  const suffix = params.size ? `?${params.toString()}` : "";
  return (
    await apiGet<ActiveCampaign[]>(`/api/v1/marketing/campaigns/active${suffix}`)
  ) ?? [];
}

export type ProductPromotionBadge = { id: number; name: string; buyQuantity: number; payQuantity: number; label: string };

/** Active "X al Y öde" rules for a product; empty on fixture data or API failure. */
export async function loadProductPromotions(slug: string) {
  if (source() === "fixture") return [] as ProductPromotionBadge[];
  return (
    await apiGet<ProductPromotionBadge[]>(`/api/v1/marketing/promotions/product/${encodeURIComponent(slug)}`)
  ) ?? [];
}

export async function loadHomeCatalog() {
  if (source() === "fixture") {
    return {
      source: "fixture" as const,
      categories: fixtureCategories,
      products: fixtureProducts,
    };
  }

  const [categories, page] = await Promise.all([
    apiGet<ApiCategory[]>("/api/v1/catalog/categories"),
    apiGet<ApiPage>("/api/v1/catalog/products?page=0&size=12"),
  ]);

  return {
    source: "api" as const,
    categories: (categories ?? []).map(categoryMetadata),
    products: (page?.items ?? []).map(summaryToProduct),
  };
}

export async function loadCategoryCatalog(slug: string, page = 0, size = 24) {
  if (source() === "fixture") {
    const category = getFixtureCategory(slug);
    if (!category) return null;
    const products = getFixtureProductsByCategory(slug);
    return {
      source: "fixture" as const,
      category,
      products,
      page: 0,
      size: products.length || size,
      totalItems: products.length,
      totalPages: products.length ? 1 : 0,
    };
  }

  const categories = await apiGet<ApiCategory[]>("/api/v1/catalog/categories");
  const match = categories?.find((category) => category.slug === slug);
  if (!match) return null;

  const result = await apiGet<ApiPage>(
    `/api/v1/catalog/categories/${encodeURIComponent(slug)}/products?page=${page}&size=${size}`,
  );
  if (!result) return null;

  return {
    source: "api" as const,
    category: categoryMetadata(match),
    products: result.items.map(summaryToProduct),
    page: result.page,
    size: result.size,
    totalItems: result.totalItems,
    totalPages: result.totalPages,
  };
}

export async function loadProductCatalog(slug: string) {
  if (source() === "fixture") {
    const product = getFixtureProduct(slug);
    if (!product) return null;
    const category = getFixtureCategory(product.categorySlug);
    const related = getFixtureProductsByCategory(product.categorySlug)
      .filter((item) => item.id !== product.id)
      .slice(0, 4);
    return { source: "fixture" as const, product, category, related };
  }

  const detail = await apiGet<ApiProduct>(`/api/v1/catalog/products/${encodeURIComponent(slug)}`);
  if (!detail) return null;

  const product = detailToProduct(detail);
  const categories = await apiGet<ApiCategory[]>("/api/v1/catalog/categories");
  const categoryMatch = categories?.find((item) => item.slug === product.categorySlug);
  const category = categoryMatch ? categoryMetadata(categoryMatch) : undefined;
  const relatedPage = product.categorySlug === "katalog"
    ? null
    : await apiGet<ApiPage>(
        `/api/v1/catalog/categories/${encodeURIComponent(product.categorySlug)}/products?page=0&size=5`,
      );

  const related = (relatedPage?.items ?? [])
    .filter((item) => item.slug !== product.slug)
    .slice(0, 4)
    .map(summaryToProduct);

  return { source: "api" as const, product, category, related };
}


export type StorefrontSearchInput = {
  q?: string;
  category?: string;
  brand?: string;
  minPrice?: string;
  maxPrice?: string;
  attribute?: string;
  sort?: string;
  page?: number;
};

type ApiSearchResponse = {
  items: ApiProductSummary[];
  page: number;
  size: number;
  totalItems: number;
  totalPages: number;
  source: "ELASTICSEARCH" | "SQL_FALLBACK";
  suggestions: string[];
};

export async function loadSearchCatalog(input: StorefrontSearchInput) {
  const q = input.q?.trim() ?? "";
  const page = Math.max(0, input.page ?? 0);

  if (source() === "fixture") {
    const normalized = q.toLocaleLowerCase("tr-TR");
    let items = fixtureProducts.filter((product) => {
      if (input.category && product.categorySlug !== input.category) return false;
      if (input.brand && product.brand.toLocaleLowerCase("tr-TR") !== input.brand.toLocaleLowerCase("tr-TR")) return false;
      if (normalized && !(`${product.brand} ${product.name} ${product.shortDescription}`).toLocaleLowerCase("tr-TR").includes(normalized)) return false;
      const price = product.priceMinor / 100;
      if (input.minPrice && price < Number(input.minPrice)) return false;
      if (input.maxPrice && price > Number(input.maxPrice)) return false;
      return true;
    });

    if (input.sort === "price-asc") items = [...items].sort((a, b) => a.priceMinor - b.priceMinor || a.id.localeCompare(b.id));
    if (input.sort === "price-desc") items = [...items].sort((a, b) => b.priceMinor - a.priceMinor || a.id.localeCompare(b.id));

    return {
      source: "fixture" as const,
      items,
      page: 0,
      totalItems: items.length,
      totalPages: items.length ? 1 : 0,
      suggestions: [] as string[],
      categories: fixtureCategories,
    };
  }

  const params = new URLSearchParams();
  if (q) params.set("q", q);
  if (input.category) params.append("category", input.category);
  if (input.brand) params.append("brand", input.brand);
  if (input.minPrice) params.set("minPrice", input.minPrice);
  if (input.maxPrice) params.set("maxPrice", input.maxPrice);
  if (input.attribute) params.append("attribute", input.attribute);
  params.set("sort", input.sort || "relevance");
  params.set("page", String(page));
  params.set("size", "24");

  const [result, apiCategories] = await Promise.all([
    apiGet<ApiSearchResponse>(`/api/v1/search?${params.toString()}`),
    apiGet<ApiCategory[]>("/api/v1/catalog/categories"),
  ]);

  if (!result) {
    return {
      source: "api" as const,
      engine: "SQL_FALLBACK" as const,
      items: [] as DemoProduct[],
      page,
      totalItems: 0,
      totalPages: 0,
      suggestions: [] as string[],
      categories: (apiCategories ?? []).map(categoryMetadata),
    };
  }

  return {
    source: "api" as const,
    engine: result.source,
    items: result.items.map(summaryToProduct),
    page: result.page,
    totalItems: result.totalItems,
    totalPages: result.totalPages,
    suggestions: result.suggestions,
    categories: (apiCategories ?? []).map(categoryMetadata),
  };
}

export type SearchFacets = { brands: {value:string;label:string}[]; attributes: {value:string;label:string}[] };
export async function loadSearchFacets(category?: string): Promise<SearchFacets> {
  if(source()==="fixture") return {brands:[...new Set(fixtureProducts.filter(p=>!category||p.categorySlug===category).map(p=>p.brand))].sort().map(b=>({value:b,label:b})),attributes:[]};
  return await apiGet<SearchFacets>(`/api/v1/search/facets?category=${encodeURIComponent(category??"")}`) ?? {brands:[],attributes:[]};
}
