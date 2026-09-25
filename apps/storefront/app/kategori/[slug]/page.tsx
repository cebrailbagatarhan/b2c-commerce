import { redirect } from "next/navigation";
import { StoreHeader } from "@/app/components/store-header";
import { CategoryExperience } from "./category-client";
import { loadCategoryCatalog } from "@/lib/catalog-data";

export const dynamic = "force-dynamic";

export default async function CategoryPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<{ state?: string; page?: string }>;
}) {
  const { slug } = await params;
  const { state, page: pageValue } = await searchParams;
  const requestedPage = Math.max(0, Number.parseInt(pageValue ?? "0", 10) || 0);
  const catalog = await loadCategoryCatalog(slug, requestedPage, 24);
  if (!catalog) redirect(`/arama?category=${encodeURIComponent(slug)}`);

  if (catalog.source === "fixture" && state === "error") throw new Error("N03 demo error state");
  const categoryProducts = catalog.source === "fixture" && state === "empty" ? [] : catalog.products;

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="catalog-page">
        <div className="storefront__notice">
          <strong>{catalog.source === "api" ? "Backend katalog API" : "Test mağazası"}</strong>
          <span>{catalog.source === "api" ? "Yalnız aktif ve yayınlanmış B2C katalog projection kayıtları gösteriliyor." : "Bu sayfadaki fiyat ve ürünler sentetik demo veridir."}</span>
        </div>
        <nav className="breadcrumbs" aria-label="Breadcrumb"><a href="/">Ana sayfa</a><span>/</span><span>{catalog.category.name}</span></nav>
        <header className="catalog-heading">
          <span>{catalog.category.kicker}</span>
          <h1>{catalog.category.name}</h1>
          <p>{catalog.category.description}</p>
        </header>
        <CategoryExperience
          products={categoryProducts}
          page={catalog.page}
          totalItems={catalog.source === "fixture" && state === "empty" ? 0 : catalog.totalItems}
          totalPages={catalog.totalPages}
        />
      </main>
    </>
  );
}
