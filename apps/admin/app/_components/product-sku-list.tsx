"use client";

import { useEffect, useState, type FormEvent } from "react";
import { adminGet } from "../../lib/admin-client";
import type { MissingAttribute, SkuPage } from "../../lib/catalog-ops";
import "../catalog-ops.css";

const SIZE = 25;

/** All SKUs and barcodes of one product, paginated (no fixed row ceiling), read-only. */
export function ProductSkuList({ productId }: { productId: number }) {
  const [page, setPage] = useState(0);
  const [query, setQuery] = useState("");
  const [applied, setApplied] = useState("");
  const [data, setData] = useState<SkuPage | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => { setPage(0); setQuery(""); setApplied(""); }, [productId]);
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true); setError("");
    void adminGet<SkuPage>(`catalog/products/${productId}/skus?page=${page}&size=${SIZE}&q=${encodeURIComponent(applied)}`, controller.signal)
      .then(result => { if (!controller.signal.aborted) setData(result); })
      .catch(failure => { if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : "SKU listesi yüklenemedi."); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [productId, page, applied]);

  const total = data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / SIZE));
  function search(event: FormEvent) { event.preventDefault(); setPage(0); setApplied(query.trim()); }

  return <div className="catalog-sku-list">
    <form className="catalog-sku-list__search" onSubmit={search}>
      <label><span>SKU, barkod veya varyantta ara</span><input type="search" maxLength={200} value={query} onChange={event => setQuery(event.target.value)} /></label>
      <button type="submit" className="table-action">Ara</button>
    </form>
    <p className="admin-note">Salt okunur. Netsis kodlarını ERP üzerinden düzeltin. Liste sayfalıdır; ürünün tüm SKU’ları görülebilir.</p>
    {loading && <p role="status">Kodlar yükleniyor…</p>}
    {error && <p role="alert">{error}</p>}
    <ul>{(data?.items ?? []).map(code => <li key={code.skuId}><strong>{code.skuCode}</strong> · {code.barcode ?? "Barkod yok"} · {code.active ? "Aktif" : "Pasif"} · Stok: {code.stockQuantity}{code.options ? ` · ${code.options}` : ""}</li>)}</ul>
    {!loading && !error && total === 0 && <p>Eşleşen SKU yok.</p>}
    {total > SIZE && <nav className="inline-actions" aria-label="SKU sayfaları">
      <button type="button" className="table-action" disabled={loading || page === 0} onClick={() => setPage(value => value - 1)}>Önceki SKU’lar</button>
      <span aria-live="polite">{total} SKU · Sayfa {page + 1} / {pages}</span>
      <button type="button" className="table-action" disabled={loading || page + 1 >= pages} onClick={() => setPage(value => value + 1)}>Sonraki SKU’lar</button>
    </nav>}
  </div>;
}

/** Required category attributes the product lacks. Silent when none are missing or the lookup fails. */
export function MissingRequiredAttributes({ productId }: { productId: number }) {
  const [missing, setMissing] = useState<MissingAttribute[]>([]);
  useEffect(() => {
    const controller = new AbortController();
    setMissing([]);
    void adminGet<MissingAttribute[]>(`catalog/products/${productId}/missing-attributes`, controller.signal)
      .then(result => { if (!controller.signal.aborted && Array.isArray(result)) setMissing(result); })
      .catch(() => { /* informational only */ });
    return () => controller.abort();
  }, [productId]);
  if (missing.length === 0) return null;
  return <p className="admin-note catalog-missing-attributes" role="status">
    Eksik zorunlu özellikler: {missing.map(item => `${item.name} (${item.requiredByCategory} kategorisi)`).join("; ")}. Bu bir uyarıdır; kaydetmeyi veya yayını engellemez.
  </p>;
}
