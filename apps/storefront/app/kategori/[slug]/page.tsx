import { notFound } from "next/navigation";
import { StoreHeader } from "@/app/components/store-header";
import { CategoryExperience } from "./category-client";
import { categories, getCategory, getProductsByCategory } from "@/lib/demo-catalog";

export function generateStaticParams() {
  return categories.map((category) => ({ slug: category.slug }));
}

export default async function CategoryPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<{ state?: string }>;
}) {
  const { slug } = await params;
  const { state } = await searchParams;
  const category = getCategory(slug);
  if (!category) notFound();
  if (state === "error") throw new Error("N03 demo error state");

  const categoryProducts = state === "empty" ? [] : getProductsByCategory(slug);

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="catalog-page">
        <div className="storefront__notice">
          <strong>Test mağazası</strong><span>Bu sayfadaki fiyat ve ürünler sentetik demo veridir.</span>
        </div>
        <nav className="breadcrumbs" aria-label="Breadcrumb">
          <a href="/">Ana sayfa</a><span>/</span><span>{category.name}</span>
        </nav>
        <header className="catalog-heading">
          <span>{category.kicker}</span>
          <h1>{category.name}</h1>
          <p>{category.description}</p>
        </header>
        <CategoryExperience products={categoryProducts} />
      </main>
    </>
  );
}
