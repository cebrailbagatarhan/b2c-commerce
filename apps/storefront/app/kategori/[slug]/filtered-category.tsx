import { StoreProductCard } from "@/app/components/store-product-card";
import { CatalogFilterFields, filteredPageHref, type CatalogFilterValues } from "@/app/components/catalog-filter-fields";
import { loadProductRatings } from "@/lib/product-rating-server";
import { loadSearchCatalog, loadSearchFacets } from "@/lib/catalog-data";
export async function FilteredCategory({slug,values}:{slug:string;values:CatalogFilterValues}) {
  const page=Math.max(0,Number.parseInt(values.page??"0",10)||0);
  const [result,facets]=await Promise.all([loadSearchCatalog({...values,category:slug,page}),loadSearchFacets(slug)]);
  const ratings=await loadProductRatings(result.items);
  const path=`/kategori/${encodeURIComponent(slug)}`;
  return <>
    <details className="category-server-filters" open><summary>Ürün filtreleri</summary><form action={path} method="get"><CatalogFilterFields values={values} facets={facets}/><button type="submit" className="h29-button h29-button--primary h29-button--md">Filtreleri uygula</button><a href={path}>Filtreleri temizle</a></form></details>
    <p role="status"><strong>{result.totalItems}</strong> ürün bulundu.</p>
    {result.items.length>0?<div className="catalog-grid">{result.items.map(product=><StoreProductCard key={product.id} product={product} ratings={ratings}/>)}</div>:<div className="catalog-empty"><h2>Aramana uygun ürün bulunamadı.</h2><p>Filtreleri değiştirip yeniden deneyin.</p><a href={path}>Filtreleri temizle</a></div>}
    {result.totalPages>1&&<nav className="catalog-pagination" aria-label="Katalog sayfaları">{page>0&&<a href={filteredPageHref(path,values,page-1)}>← Önceki</a>}<span>Sayfa {page+1} / {result.totalPages}</span>{page+1<result.totalPages&&<a href={filteredPageHref(path,values,page+1)}>Sonraki →</a>}</nav>}
  </>;
}
