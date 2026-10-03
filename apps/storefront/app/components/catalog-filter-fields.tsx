import type { SearchFacets } from "@/lib/catalog-data";
export type CatalogFilterValues = { q?:string;brand?:string;attribute?:string;minPrice?:string;maxPrice?:string;sort?:string;page?:string };
export function CatalogFilterFields({values,facets}:{values:CatalogFilterValues;facets:SearchFacets}) {
  return <>
    <label><span>Ürünlerde ara</span><input type="search" name="q" defaultValue={values.q??""} placeholder="Ürün, SKU veya barkod" maxLength={120}/></label>
    <label><span>Marka</span><select aria-label="Marka" name="brand" defaultValue={values.brand??""}><option value="">Tüm markalar</option>{values.brand&&!facets.brands.some(b=>b.value===values.brand)&&<option value={values.brand}>{values.brand}</option>}{facets.brands.map(b=><option key={b.value} value={b.value}>{b.label}</option>)}</select></label>
    <label><span>Özellik</span><select aria-label="Özellik" name="attribute" defaultValue={values.attribute??""}><option value="">Tüm özellikler</option>{values.attribute&&!facets.attributes.some(a=>a.value===values.attribute)&&<option value={values.attribute}>{values.attribute}</option>}{facets.attributes.map(a=><option key={a.value} value={a.value}>{a.label}</option>)}</select></label>
    <label><span>Min. fiyat</span><input type="number" name="minPrice" min="0" step="0.01" defaultValue={values.minPrice??""}/></label>
    <label><span>Maks. fiyat</span><input type="number" name="maxPrice" min="0" step="0.01" defaultValue={values.maxPrice??""}/></label>
    <label><span>Sıralama</span><select aria-label="Sıralama" name="sort" defaultValue={values.sort??"relevance"}><option value="relevance">Önerilen</option><option value="newest">En yeni</option><option value="price-asc">Fiyat artan</option><option value="price-desc">Fiyat azalan</option></select></label>
  </>;
}
export function filteredPageHref(path:string,values:CatalogFilterValues,page:number) {
  const query=new URLSearchParams();Object.entries(values).forEach(([key,value])=>{if(value&&key!=="page"&&key!=="state")query.set(key,value);});query.set("page",String(page));return `${path}?${query}`;
}
