import { StoreHeader } from "@/app/components/store-header";
import { StoreProductCard } from "@/app/components/store-product-card";
import { loadSearchCatalog } from "@/lib/catalog-data";

export const dynamic = "force-dynamic";

type SearchParams = {
  q?: string;
  category?: string;
  brand?: string;
  minPrice?: string;
  maxPrice?: string;
  attribute?: string;
  sort?: string;
  page?: string;
};

function pageHref(params: SearchParams, page: number) {
  const next = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value && key !== "page") next.set(key, value);
  });
  next.set("page", String(page));
  return `/arama?${next.toString()}`;
}

export default async function SearchPage({ searchParams }: { searchParams: Promise<SearchParams> }) {
  const params = await searchParams;
  const page = Math.max(0, Number.parseInt(params.page ?? "0", 10) || 0);
  const result = await loadSearchCatalog({
    q: params.q,
    category: params.category,
    brand: params.brand,
    minPrice: params.minPrice,
    maxPrice: params.maxPrice,
    attribute: params.attribute,
    sort: params.sort,
    page,
  });

  return (
    <>
      <StoreHeader />
      <main id="main-content" className="search-page">
        <div className="storefront__notice">
          <strong>{result.source === "api" ? "Katalog araması" : "Test araması"}</strong>
          <span>
            {result.source === "api"
              ? `Kaynak: ${result.engine === "ELASTICSEARCH" ? "Elasticsearch" : "SQL fallback"} · sonuçlar PostgreSQL public projection'dan hydrate edilir.`
              : "Fixture modu yalnız UI regresyonu içindir."}
          </span>
        </div>

        <nav className="breadcrumbs" aria-label="Breadcrumb"><a href="/">Ana sayfa</a><span>/</span><span>Arama</span></nav>

        <header className="search-heading">
          <span>Ürün keşfi</span>
          <h1>{params.q ? <>“{params.q}” için sonuçlar</> : "Tüm ürünlerde ara"}</h1>
          <p><strong>{result.totalItems}</strong> sonuç bulundu.</p>
        </header>

        {result.suggestions.length > 0 && (
          <div className="search-suggestions" aria-label="Arama önerileri">
            <span>Bunu mu aradın?</span>
            {result.suggestions.map((suggestion) => (
              <a key={suggestion} href={`/arama?q=${encodeURIComponent(suggestion)}`}>{suggestion}</a>
            ))}
          </div>
        )}

        <div className="search-layout">
          <aside className="search-filters">
            <form method="get" action="/arama">
              <label>
                <span>Arama</span>
                <input name="q" type="search" defaultValue={params.q ?? ""} placeholder="Ürün, SKU veya barkod" />
              </label>
              <label>
                <span>Kategori</span>
                <select name="category" defaultValue={params.category ?? ""}>
                  <option value="">Tüm kategoriler</option>
                  {result.categories.map((category) => <option value={category.slug} key={category.slug}>{category.name}</option>)}
                </select>
              </label>
              <label>
                <span>Marka slug</span>
                <input name="brand" defaultValue={params.brand ?? ""} placeholder="örn. n07-test-brand" />
              </label>
              <div className="search-price-row">
                <label><span>Min. fiyat</span><input name="minPrice" inputMode="decimal" defaultValue={params.minPrice ?? ""} /></label>
                <label><span>Maks. fiyat</span><input name="maxPrice" inputMode="decimal" defaultValue={params.maxPrice ?? ""} /></label>
              </div>
              <label>
                <span>Özellik</span>
                <input name="attribute" defaultValue={params.attribute ?? ""} placeholder="örn. renk:siyah" />
              </label>
              <label>
                <span>Sıralama</span>
                <select name="sort" defaultValue={params.sort ?? "relevance"}>
                  <option value="relevance">Önerilen</option>
                  <option value="newest">En yeni</option>
                  <option value="price-asc">Fiyat artan</option>
                  <option value="price-desc">Fiyat azalan</option>
                </select>
              </label>
              <button className="h29-button h29-button--primary h29-button--md" type="submit">Filtreleri uygula</button>
              <a className="search-reset" href="/arama">Temizle</a>
            </form>
          </aside>

          <section className="search-results" aria-label="Arama sonuçları">
            {result.items.length > 0 ? (
              <>
                <div className="catalog-grid">
                  {result.items.map((product) => <StoreProductCard product={product} key={product.id} />)}
                </div>
                {result.totalPages > 1 && (
                  <nav className="catalog-pagination" aria-label="Arama sonuç sayfaları">
                    {page > 0 && <a href={pageHref(params, page - 1)}>← Önceki</a>}
                    <span>Sayfa {page + 1} / {result.totalPages}</span>
                    {page + 1 < result.totalPages && <a href={pageHref(params, page + 1)}>Sonraki →</a>}
                  </nav>
                )}
              </>
            ) : (
              <div className="catalog-empty">
                <span>0 sonuç</span>
                <h2>Aramana uygun ürün bulunamadı.</h2>
                <p>Yazımı veya filtreleri değiştirip tekrar dene.</p>
                <a className="h29-button h29-button--secondary h29-button--md" href="/arama">Filtreleri temizle</a>
              </div>
            )}
          </section>
        </div>
      </main>
    </>
  );
}
