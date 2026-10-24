import { brand } from "@29harf/ui/brand";
import { FilteredCategory } from "./filtered-category";
import type { CatalogFilterValues } from "@/app/components/catalog-filter-fields";
import { loadEditorial } from "@/lib/editorial";
import { CategoryPhoto } from "@/app/components/category-photo";
import { categoryPhoto } from "@/lib/category-photos";
import { cache } from "react";
import type { Metadata } from "next";
import { redirect } from "next/navigation";
import { JsonLd } from "@/app/components/json-ld";
import { absoluteUrl, breadcrumbJsonLd, listingCanonicalUrl, listingPage, listingRobots, metaDescription, metaTitle } from "@/lib/seo";
import { StoreHeader } from "@/app/components/store-header";
import { CategoryExperience } from "./category-client";
import { CampaignStrip } from "@/app/components/campaign-strip";
import { loadActiveCampaigns, loadCategoryCatalog } from "@/lib/catalog-data";

export const dynamic = "force-dynamic";

const getCategory = cache(loadCategoryCatalog);

export async function generateMetadata({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<Record<string, string | string[] | undefined>>;
}): Promise<Metadata> {
  const { slug } = await params;
  const query = await searchParams;
  const page = listingPage(query.page);
  const catalog = await getCategory(slug, page, 24);
  // Missing categories redirect to search: no canonical, no indexing.
  if (!catalog) return { title: "Kategori bulunamadı", robots: { index: false, follow: false } };
  // Filter/sort/tracking parameters canonicalize to the clean category URL; only the page number is kept.
  // Two or more filters, or a sort order, is noindex (see listingRobots).
  const canonical = listingCanonicalUrl("kategori", slug, page);
  const title = metaTitle(catalog.category.name) + (page > 0 ? ` - Sayfa ${page + 1}` : "");
  const description = metaDescription(catalog.category.description, `${catalog.category.name} kategorisindeki ürünleri fiyat, marka ve özelliklerine göre karşılaştırın; ${brand.name} güvencesiyle sipariş verin.`);
  const photo = categoryPhoto(slug);
  const image = photo ? absoluteUrl(photo) : undefined;
  return {
    title,
    description,
    robots: listingRobots(query),
    ...(canonical ? { alternates: { canonical } } : {}),
    openGraph: { type: "website", title, description, ...(canonical ? { url: canonical } : {}), ...(image ? { images: [{ url: image, alt: catalog.category.name }] } : {}) },
    twitter: { card: image ? "summary_large_image" : "summary", title, description, ...(image ? { images: [image] } : {}) },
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
  const requestedPage = listingPage(pageValue);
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
