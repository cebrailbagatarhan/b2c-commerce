"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { adminGet, type AdminCategory } from "../../lib/admin-client";
import { catalogQuality } from "../../lib/catalog-export";
import { filterParams, noCatalogFilters, publicationLabel, toCatalogFilters, type CatalogFilters, type SkuPage } from "../../lib/catalog-ops";
import "../catalog-ops.css";
import { CatalogSavedFilters } from "./catalog-saved-filters";
import { CatalogSkuExport } from "./catalog-sku-export";

const SIZE = 50;
const money = (value: number | null) => value === null ? "—" : new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(value);

/** Code review at SKU level: every SKU of the filtered catalog, server-side pagination with exact totals. */
export function SkuReviewScreen() {
  const [draft, setDraft] = useState<CatalogFilters>(noCatalogFilters);
  const [filters, setFilters] = useState<CatalogFilters>(noCatalogFilters);
  const [categories, setCategories] = useState<AdminCategory[]>([]);
  const [page, setPage] = useState(0);
  const [data, setData] = useState<SkuPage | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const initial = toCatalogFilters({ q: params.get("q") ?? "", quality: params.get("quality") ?? "ALL", publication: params.get("publication") ?? "ALL" });
    setDraft(initial); setFilters(initial);
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    void adminGet<AdminCategory[]>("catalog/categories", controller.signal).then(rows => { if (!controller.signal.aborted) setCategories(rows); }).catch(() => { /* filter still works without the list */ });
    return () => controller.abort();
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError("");
    void adminGet<SkuPage>(`catalog/skus?${filterParams(filters)}&page=${page}&size=${SIZE}`, controller.signal)
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(failure => { if (!controller.signal.aborted) { setData(null); setError(failure instanceof Error ? failure.message : "SKU listesi yüklenemedi."); } })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [filters, page, revision]);

  function apply(event: FormEvent) { event.preventDefault(); setPage(0); setFilters({ ...draft, q: draft.q.trim() }); }
  function applySaved(saved: CatalogFilters) { setDraft(saved); setFilters(saved); setPage(0); }

  const total = data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / SIZE));

  return <section className="admin-section" id="sku-review">
    <div className="admin-section-heading">
      <div><span>Katalog</span><h1>Kod incelemesi</h1></div>
      <Link className="table-action" href="/urunler">Ürün listesine dön</Link>
    </div>
    <p className="admin-note">Her SKU ayrı satırdır; sayfalama sunucudadır ve toplam eşleşme sayısı gerçektir. Barkod ve stok kontrollerinde yalnız sorunlu SKU’lar listelenir, diğer kontroller ürünün tüm SKU’larını getirir. Liste salt okunurdur; Netsis kodlarını ERP üzerinden düzeltin.</p>
    <form className="admin-list-tools catalog-filters" onSubmit={apply} aria-label="SKU filtreleri">
      <label><span>SKU, barkod veya ürün ara</span><input type="search" maxLength={200} value={draft.q} onChange={event => setDraft({ ...draft, q: event.target.value })} placeholder="Ad, SKU, barkod, marka veya kategori" /></label>
      <label><span>Kaynak filtresi</span><select value={draft.source} onChange={event => setDraft({ ...draft, source: event.target.value })}><option value="ALL">Tüm kaynaklar</option><option value="ERP">Netsis</option><option value="ADMIN">Manuel</option></select></label>
      <label><span>Yayın filtresi</span><select value={draft.publication} onChange={event => setDraft({ ...draft, publication: event.target.value })}><option value="ALL">Tüm yayın durumları</option><option value="DRAFT">Taslak</option><option value="PUBLISHED">Yayında</option><option value="ARCHIVED">Arşiv</option></select></label>
      <label><span>Kategori filtresi</span><select value={draft.category} onChange={event => setDraft({ ...draft, category: event.target.value })}><option value="">Tüm kategoriler</option>{categories.map(category => <option key={category.id} value={category.slug}>{category.name}</option>)}</select></label>
      <label><span>Kod kontrolü</span><select value={draft.quality} onChange={event => setDraft({ ...draft, quality: event.target.value })}><option value="ALL">Tüm SKU’lar</option>{Object.entries(catalogQuality).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
      <button type="submit" className="primary-action">Filtreleri uygula</button>
      <button type="button" className="table-action" onClick={() => { setDraft(noCatalogFilters); setFilters(noCatalogFilters); setPage(0); }}>Temizle</button>
    </form>
    <CatalogSavedFilters current={filters} onApply={applySaved} />
    <CatalogSkuExport filters={filters} />
    {loading && <p role="status">SKU’lar yükleniyor…</p>}
    {error && <div role="alert"><p>{error}</p><button className="table-action" type="button" onClick={() => setRevision(value => value + 1)}>Tekrar yükle</button></div>}
    <div className="table-wrap" tabIndex={0}>
      <table>
        <thead><tr><th>SKU</th><th>Barkod</th><th>Ürün</th><th>Varyant</th><th>Fiyat</th><th>Stok</th><th>Durum</th><th>Kontroller</th></tr></thead>
        <tbody>
          {(data?.items ?? []).map(row => <tr key={row.skuId}>
            <td><strong>{row.skuCode}</strong><small>{row.skuSource === "ERP" ? "NETSIS" : "MANUEL"}</small></td>
            <td>{row.barcode ?? "Barkod yok"}</td>
            <td><strong>{row.productName}</strong><small>{row.categoryName ?? "Kategori yok"}</small></td>
            <td>{row.options ?? (row.variantKey === "default" ? "—" : row.variantKey)}</td>
            <td>{money(row.publicPrice)}</td>
            <td>{row.stockQuantity} {row.unit}</td>
            <td>{publicationLabel[row.publicationStatus] ?? row.publicationStatus} · {row.active ? "SKU aktif" : "SKU pasif"}{!row.productActive ? " · ürün pasif" : ""}</td>
            <td className="sku-review-flags">{!row.missingBarcode && !row.duplicateBarcode && !row.noStock ? "Eksik bulunmadı" : <>
              {row.missingBarcode && <small>{catalogQuality.MISSING_BARCODE}</small>}
              {row.duplicateBarcode && <small>{catalogQuality.DUPLICATE_BARCODE}</small>}
              {row.noStock && <small>Stok yok</small>}</>}</td>
          </tr>)}
          {!loading && !error && (data?.items.length ?? 0) === 0 && <tr><td colSpan={8}>Aramana uygun SKU yok.</td></tr>}
        </tbody>
      </table>
    </div>
    <nav className="inline-actions catalog-pagination" aria-label="SKU sayfaları">
      <button className="table-action" type="button" disabled={loading || page === 0} onClick={() => setPage(value => value - 1)}>Önceki sayfa</button>
      <span aria-live="polite">{loading ? "Yükleniyor…" : error ? "Liste kullanılamıyor" : `${total} SKU · Sayfa ${page + 1} / ${pages}`}</span>
      <button className="table-action" type="button" disabled={loading || !!error || (page + 1) * SIZE >= total} onClick={() => setPage(value => value + 1)}>Sonraki sayfa</button>
    </nav>
  </section>;
}
