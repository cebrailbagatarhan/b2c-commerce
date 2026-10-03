import { FilteredCategory } from "./filtered-category";
import type { CatalogFilterValues } from "@/app/components/catalog-filter-fields";
import { loadEditorial } from "@/lib/editorial";
import { CategoryPhoto } from "@/app/components/category-photo";
import { categoryPhoto } from "@/lib/category-photos";
import { redirect } from "next/navigation";
import { StoreHeader } from "@/app/components/store-header";
import { CategoryExperience } from "./category-client";
import { CampaignStrip } from "@/app/components/campaign-strip";
import { loadActiveCampaigns, loadCategoryCatalog } from "@/lib/catalog-data";

export const dynamic = "force-dynamic";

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
