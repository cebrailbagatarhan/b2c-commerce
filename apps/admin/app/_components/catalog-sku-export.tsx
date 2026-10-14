"use client";

import { useEffect, useRef, useState } from "react";
import { downloadName, filterParams, type CatalogFilters } from "../../lib/catalog-ops";
import "../catalog-ops.css";

type Format = "csv" | "xlsx";

/**
 * Downloads EVERY SKU of the filtered catalog (not the visible page). The file is produced and streamed by the
 * API from one database snapshot; the browser only saves it. Refused whole (never truncated) above the limit.
 */
export function CatalogSkuExport({ filters }: { filters: CatalogFilters }) {
  const [busy, setBusy] = useState<Format | null>(null);
  const [error, setError] = useState("");
  const inFlight = useRef(false);
  const mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);

  async function download(format: Format) {
    if (inFlight.current) return;
    inFlight.current = true; setBusy(format); setError("");
    try {
      const params = filterParams(filters); params.set("format", format);
      const response = await fetch(`/api/admin/catalog/skus/export?${params}`, { credentials: "include", cache: "no-store" });
      if (!response.ok) {
        let message = `Dışa aktarma başarısız: ${response.status}`;
        try { const payload = await response.json() as { error?: string; message?: string }; message = payload.error ?? payload.message ?? message; } catch { /* keep default */ }
        throw new Error(message);
      }
      const blob = await response.blob();
      if (!mounted.current) return;
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = downloadName(response.headers.get("content-disposition"), `29harf-sku-katalog.${format}`);
      document.body.appendChild(link);
      try { link.click(); } finally { link.remove(); window.setTimeout(() => URL.revokeObjectURL(url), 30_000); }
    } catch (failure) {
      if (mounted.current) setError(failure instanceof Error ? failure.message : "Dosya hazırlanamadı. Lütfen tekrar deneyin.");
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(null);
    }
  }

  return <section className="catalog-sku-export" aria-label="Tüm SKU'ları dışa aktar" aria-busy={busy !== null}>
    <strong>Tüm SKU’ları dışa aktar</strong>
    <p className="admin-note">Uygulanan filtrelerin bütün eşleşmeleri, sayfa sınırı olmadan; her SKU ayrı satır. Barkod ve stok kontrollerinde yalnız sorunlu SKU’lar yer alır. SKU ve barkodlar metin olarak yazılır, baştaki sıfırlar korunur — Excel (.xlsx) tercih edin; CSV’yi Excel’de doğrudan açarsanız sıfırlar silinebilir.</p>
    <div className="inline-actions" role="group" aria-label="SKU dosyası biçimi">
      <button type="button" className="table-action" disabled={busy !== null} onClick={() => void download("xlsx")}>Tüm SKU’ları Excel’e aktar</button>
      <button type="button" className="table-action" disabled={busy !== null} onClick={() => void download("csv")}>Tüm SKU’ları CSV’ye aktar</button>
    </div>
    {busy && <small role="status">Dosya hazırlanıyor… Büyük kataloglarda bir süre sürebilir.</small>}
    {error && <p role="alert">{error}</p>}
  </section>;
}
