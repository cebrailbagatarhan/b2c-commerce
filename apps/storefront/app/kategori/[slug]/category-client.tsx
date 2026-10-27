"use client";

import { useMemo, useState } from "react";
import { Button, Drawer, TextInput } from "@29harf/ui";
import { StoreProductCard } from "@/app/components/store-product-card";
import type { DemoProduct } from "@/lib/demo-catalog";

type PriceRange = "all" | "0-500" | "500-1000" | "1000-plus";
type SortMode = "recommended" | "price-asc" | "price-desc";

function FilterBody({
  query,
  setQuery,
  priceRange,
  setPriceRange,
  groupName,
}: {
  query: string;
  setQuery: (value: string) => void;
  priceRange: PriceRange;
  setPriceRange: (value: PriceRange) => void;
  groupName: string;
}) {
  return (
    <div className="catalog-filter">
      <TextInput label="Ürünlerde ara" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Örn. defter" />
      <fieldset>
        <legend>Fiyat aralığı</legend>
        <label><input type="radio" name={groupName} checked={priceRange === "all"} onChange={() => setPriceRange("all")} /> Tüm fiyatlar</label>
        <label><input type="radio" name={groupName} checked={priceRange === "0-500"} onChange={() => setPriceRange("0-500")} /> 0 – 500 TL</label>
        <label><input type="radio" name={groupName} checked={priceRange === "500-1000"} onChange={() => setPriceRange("500-1000")} /> 500 – 1.000 TL</label>
        <label><input type="radio" name={groupName} checked={priceRange === "1000-plus"} onChange={() => setPriceRange("1000-plus")} /> 1.000 TL ve üzeri</label>
      </fieldset>
    </div>
  );
}

export function CategoryExperience({
  products,
  page,
  totalItems,
  totalPages,
}: {
  products: DemoProduct[];
  page: number;
  totalItems: number;
  totalPages: number;
}) {
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [priceRange, setPriceRange] = useState<PriceRange>("all");
  const [sort, setSort] = useState<SortMode>("recommended");

  const visible = useMemo(() => {
    const normalized = query.trim().toLocaleLowerCase("tr-TR");
    let next = products.filter((product) => {
      if (
        normalized
        && !`${product.brand} ${product.name} ${product.shortDescription}`
          .toLocaleLowerCase("tr-TR")
          .includes(normalized)
      ) {
        return false;
      }

      const price = product.priceMinor / 100;
      if (priceRange === "0-500" && !(price >= 0 && price <= 500)) return false;
      if (priceRange === "500-1000" && !(price > 500 && price <= 1000)) return false;
      if (priceRange === "1000-plus" && price <= 1000) return false;
      return true;
    });

    if (sort === "price-asc") {
      next = [...next].sort((a, b) => a.priceMinor - b.priceMinor || a.id.localeCompare(b.id));
    } else if (sort === "price-desc") {
      next = [...next].sort((a, b) => b.priceMinor - a.priceMinor || a.id.localeCompare(b.id));
    }

    return next;
  }, [products, query, priceRange, sort]);

  function resetFilters() {
    setQuery("");
    setPriceRange("all");
  }

  return (
    <>
      <div className="catalog-toolbar">
        <Button className="catalog-toolbar__filter" variant="secondary" onClick={() => setDrawerOpen(true)}>Filtrele</Button>
        <span><strong>{visible.length}</strong>{visible.length !== totalItems ? ` / ${totalItems}` : ""} ürün</span>
        <label>Sırala
          <select value={sort} onChange={(event) => setSort(event.target.value as SortMode)} aria-label="Ürün sıralaması">
            <option value="recommended">Önerilen</option>
            <option value="price-asc">Fiyat artan</option>
            <option value="price-desc">Fiyat azalan</option>
          </select>
        </label>
      </div>
      <div className="catalog-layout">
        <aside className="catalog-sidebar" aria-label="Ürün filtreleri">
          <FilterBody
            query={query}
            setQuery={setQuery}
            priceRange={priceRange}
            setPriceRange={setPriceRange}
            groupName="desktop-price-range"
          />
        </aside>
        <div>
          {visible.length ? (
            <>
              <div className="catalog-grid">{visible.map((product) => <StoreProductCard product={product} key={product.id} />)}</div>
              {totalPages > 1 && (
                <nav className="catalog-pagination" aria-label="Katalog sayfaları">
                  {page > 0 && <a href={`?page=${page - 1}`}>← Önceki</a>}
                  <span>Sayfa {page + 1} / {totalPages}</span>
                  {page + 1 < totalPages && <a href={`?page=${page + 1}`}>Sonraki →</a>}
                </nav>
              )}
            </>
          ) : (
            <div className="catalog-empty">
              <span>0 sonuç</span>
              <h2>Aramana uygun ürün bulunamadı.</h2>
              <p>Arama ifadesini veya fiyat aralığını değiştir.</p>
              <Button variant="secondary" onClick={resetFilters}>Filtreleri temizle</Button>
            </div>
          )}
        </div>
      </div>
      <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title="Filtreler" description="Kategori içindeki ürünleri daralt">
        <FilterBody
          query={query}
          setQuery={setQuery}
          priceRange={priceRange}
          setPriceRange={setPriceRange}
          groupName="mobile-price-range"
        />
        <Button className="catalog-filter__apply" onClick={() => setDrawerOpen(false)}>Sonuçları göster</Button>
      </Drawer>
    </>
  );
}
