import { FilteredCategory } from "./filtered-category";
import type { CatalogFilterValues } from "@/app/components/catalog-filter-fields";
import { loadEditorial } from "@/lib/editorial";
import { CategoryPhoto } from "@/app/components/category-photo";
import { categoryPhoto } from "@/lib/category-photos";
import { cache } from "react";
import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { JsonLd } from "@/app/components/json-ld";
import { breadcrumbJsonLd, slugCanonicalUrl, truncate } from "@/lib/seo";
import { StoreHeader } from "@/app/components/store-header";
import { CategoryExperience } from "./category-client";
import { CampaignStrip } from "@/app/components/campaign-strip";
import { loadActiveCampaigns, loadCategoryCatalog } from "@/lib/catalog-data";

export const dynamic = "force-dynamic";

const getCategory = cache(loadCategoryCatalog);

export async function generateMetadata({ params }: { params: Promise<{ slug: string }> }): Promise<Metadata> {
  const { slug } = await params;
  const catalog = await getCategory(slug, 0, 24);
  // Missing categories redirect to search: no canonical, no indexing.
  if (!catalog) return { title: "Kategori bulunamadı", robots: { index: false, follow: false } };
  // Filtered/paginated URLs (query params) canonicalize to the clean category URL.
  const canonical = slugCanonicalUrl("kategori", slug);
  const description = truncate(catalog.category.description);
  return {
    title: catalog.category.name,
    description,
    ...(canonical ? { alternates: { canonical } } : {}),
    openGraph: { type: "website", title: catalog.category.name, description, ...(canonical ? { url: canonical } : {}) },
  };
}

export default async function CategoryPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<CatalogFilterValues & { state?: string }>;
}) {
  const { slug } = await params;
  const values = await searchParams;
  const { state, page: pageValue } = values;
  const requestedPage = Math.max(0, Number.parseInt(pageValue ?? "0", 10) || 0);
  const [catalog, campaigns, editorial] = await Promise.all([
    loadCategoryCatalog(slug, requestedPage, 24),
    loadActiveCampaigns({ category: slug }),
    loadEditorial(),
  ]);
  const image = editorial?.categories.find(c=>c.slug===slug)?.image;
  const hasPhoto = !!image?.assetId || !!categoryPhoto(slug);
  if (!catalog) redirect(`/arama?category=${encodeURIComponent(slug)}`);

  if (catalog.source === "fixture" && state === "error") throw new Error("N03 demo error state");
  const categoryProducts = catalog.source === "fixture" && state === "empty" ? [] : catalog.products;

  return (
    <>
      <StoreHeader />
      <JsonLd data={breadcrumbJsonLd([
        { name: "Ana sayfa", path: "/" },
        { name: catalog.category.name, path: `/kategori/${slug}` },
      ])} />
      <main id="main-content" className="catalog-page">
        <div className="storefront__notice">
          <strong>{"Test mağazası"}</strong>
          <span>{catalog.source === "api" ? "Ürünleri inceleyip sepetinizi hazırlayabilirsiniz; bu ortamda gerçek ödeme alınmaz." : "Bu sayfadaki fiyat ve ürünler sentetik demo veridir."}</span>
        </div>
        <CampaignStrip campaigns={campaigns} />
        <nav className="breadcrumbs" aria-label="Breadcrumb"><a href="/">Ana sayfa</a><span>/</span><span>{catalog.category.name}</span></nav>
        <header className={`catalog-heading catalog-heading--editorial${hasPhoto ? " catalog-heading--with-photo" : ""}`}>
          <div><span>{catalog.category.kicker}</span>
          <h1>{catalog.category.name}</h1>
          <p>{catalog.category.description}</p></div>
          {hasPhoto && <div className="catalog-heading__photo"><CategoryPhoto slug={slug} priority image={image} /></div>}
        </header>
        {catalog.source === "api" ? <FilteredCategory slug={slug} values={values}/> : <CategoryExperience
          products={categoryProducts}
          page={catalog.page}
          totalItems={catalog.source === "fixture" && state === "empty" ? 0 : catalog.totalItems}
          totalPages={catalog.totalPages}
        />}
      </main>
    </>
  );
}
