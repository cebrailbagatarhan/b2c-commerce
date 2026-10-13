import type { MetadataRoute } from "next";
import { apiGet } from "@/lib/catalog-data";
import { loadCollections } from "@/lib/discovery-data";
import { indexingEnabled, sitemapEntries } from "@/lib/seo";

export const dynamic = "force-dynamic";

type ApiSitemap = {
  categories: { slug: string; updatedAt: string }[];
  products: { slug: string; updatedAt: string }[];
};

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  if (!indexingEnabled()) return [];
  const fixture = process.env.STOREFRONT_CATALOG_SOURCE === "fixture";
  let catalog: ApiSitemap = { categories: [], products: [] };
  const campaigns: { slug: string }[] = [];
  if (!fixture) {
    try {
      catalog = (await apiGet<ApiSitemap>("/api/v1/catalog/sitemap")) ?? catalog;
      for (let page = 0; page < 20; page++) {
        const result = await loadCollections("CURRENT", page);
        campaigns.push(...result.items);
        if ((page + 1) * 24 >= result.totalItems) break;
      }
    } catch {
      // API unavailable: still serve the static entries instead of failing the crawl.
    }
  }
  return sitemapEntries({ ...catalog, campaigns });
}
