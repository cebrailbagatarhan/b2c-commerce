"use client";

import { useMemo, useState } from "react";
import { Button, Drawer, TextInput } from "@29harf/ui";
import { StoreProductCard } from "@/app/components/store-product-card";
import type { DemoProduct } from "@/lib/demo-catalog";

function FilterBody({ query, setQuery }: { query: string; setQuery: (value: string) => void }) {
  return (
    <div className="catalog-filter">
      <TextInput label="Ürünlerde ara" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Örn. defter" />
      <fieldset>
        <legend>Marka</legend>
        <label><input type="checkbox" /> 29 Harf Seçkisi</label>
        <label><input type="checkbox" /> 29 Harf Paper</label>
        <label><input type="checkbox" /> 29 Harf Home</label>
      </fieldset>
      <fieldset>
        <legend>Demo fiyat aralığı</legend>
        <label><input type="checkbox" /> 0 – 500 TL</label>
        <label><input type="checkbox" /> 500 – 1.000 TL</label>
        <label><input type="checkbox" /> 1.000 TL ve üzeri</label>
      </fieldset>
    </div>
  );
}

export function CategoryExperience({ products }: { products: DemoProduct[] }) {
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [query, setQuery] = useState("");
  const visible = useMemo(() => {
    const normalized = query.trim().toLocaleLowerCase("tr-TR");
    if (!normalized) return products;
    return products.filter((product) =>
      `${product.brand} ${product.name} ${product.shortDescription}`.toLocaleLowerCase("tr-TR").includes(normalized),
    );
  }, [products, query]);

  return (
    <>
      <div className="catalog-toolbar">
        <Button className="catalog-toolbar__filter" variant="secondary" onClick={() => setDrawerOpen(true)}>Filtrele</Button>
        <span><strong>{visible.length}</strong> demo ürün</span>
        <label>Sırala
          <select defaultValue="recommended" aria-label="Ürün sıralaması">
            <option value="recommended">Önerilen</option>
            <option value="price-asc">Fiyat artan</option>
            <option value="price-desc">Fiyat azalan</option>
          </select>
        </label>
      </div>
      <div className="catalog-layout">
        <aside className="catalog-sidebar" aria-label="Ürün filtreleri">
          <FilterBody query={query} setQuery={setQuery} />
        </aside>
        <div>
          {visible.length ? (
            <div className="catalog-grid">{visible.map((product) => <StoreProductCard product={product} key={product.id} />)}</div>
          ) : (
            <div className="catalog-empty">
              <span>0 sonuç</span>
              <h2>Aramana uygun demo ürün bulunamadı.</h2>
              <p>Arama ifadesini değiştir veya filtreleri temizle.</p>
              <Button variant="secondary" onClick={() => setQuery("")}>Aramayı temizle</Button>
            </div>
          )}
        </div>
      </div>
      <Drawer open={drawerOpen} onClose={() => setDrawerOpen(false)} title="Filtreler" description="Kategori içindeki demo ürünleri daralt">
        <FilterBody query={query} setQuery={setQuery} />
        <Button className="catalog-filter__apply" onClick={() => setDrawerOpen(false)}>Sonuçları göster</Button>
      </Drawer>
    </>
  );
}
