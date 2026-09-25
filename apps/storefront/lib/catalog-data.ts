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
};

type ApiProduct = {
  slug: string;
  name: string;
  description: string | null;
  brand: string | null;
  primaryCategorySlug: string | null;
  images: ApiImage[];
  variants: ApiVariant[];
};

const visualFallbacks: Record<string, { visual: DemoVisualKind; tone: string }> = {
  elektronik: { visual: "headphones", tone: "mint" },
  "ev-yasam": { visual: "organizer", tone: "sand" },
  kirtasiye: { visual: "notebook", tone: "peach" },
  "kisisel-bakim": { visual: "dryer", tone: "rose" },
  "anne-cocuk": { visual: "backpack", tone: "sky" },
  "spor-outdoor": { visual: "bottle", tone: "aqua" },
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

async function apiGet<T>(path: string): Promise<T | null> {
  const response = await fetch(apiBaseUrl() + path, {
    headers: { Accept: "application/json" },
    cache: "no-store",
  });

  if (response.status === 404) return null;
  if (!response.ok) {
    throw new Error(`Catalog API ${response.status} for ${path}`);
  }
  return (await response.json()) as T;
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

function summaryToProduct(product: ApiProductSummary): DemoProduct {
  const fallback = fallbackFor(product.categorySlug);
  return {
    id: product.slug,
    slug: product.slug,
    categorySlug: product.categorySlug,
    brand: product.brand ?? "29 Harf AVM",
    name: product.name,
    shortDescription: product.description ?? "29 Harf AVM katalog ürünü.",
    priceMinor: minor(product.publicPrice),
    currency: "TRY",
    visual: fallback.visual,
    tone: fallback.tone,
    features: [],
    source: "api",
    imageUrl: product.imageUrl ?? undefined,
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
    brand: product.brand ?? "29 Harf AVM",
    name: product.name,
    shortDescription: product.description ?? "29 Harf AVM katalog ürünü.",
    priceMinor: minor(pricedVariant?.publicPrice ?? 0),
    currency: "TRY",
    visual: fallback.visual,
    tone: fallback.tone,
    features: features.length ? features : ["Commerce API katalog projection"],
    source: "api",
    imageUrl: product.images[0]?.url,
    imageAlt: product.images[0]?.altText ?? product.name,
    images: product.images.map((image) => ({
      url: image.url,
      altText: image.altText ?? product.name,
    })),
    stockQuantity: pricedVariant?.stockQuantity,
  };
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
