"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { adminGet, adminRequest } from "../../lib/admin-client";
import { downloadName, filterParams, type CatalogFilters } from "../../lib/catalog-ops";
import "../catalog-ops.css";

type Format = "csv" | "xlsx";

export type ExportJob = {
  id: string; status: "PENDING" | "IN_PROGRESS" | "DONE" | "FAILED" | "EXPIRED"; format: Format;
  totalRows: number | null; processedRows: number; progressPercent: number;
  fileName: string | null; fileSize: number | null; error: string | null;
  createdAt: string; finishedAt: string | null; expiresAt: string | null; downloadable: boolean; mine: boolean;
};

const statusText: Record<ExportJob["status"], string> = {
  PENDING: "Sırada", IN_PROGRESS: "Hazırlanıyor", DONE: "Hazır", FAILED: "Başarısız", EXPIRED: "Süresi doldu",
};
const active = (job: ExportJob) => job.status === "PENDING" || job.status === "IN_PROGRESS";
const POLL_MS = 3000;

function sizeText(bytes: number | null) {
  if (bytes === null) return "";
  return bytes >= 1024 * 1024 ? `${(bytes / 1024 / 1024).toLocaleString("tr-TR", { maximumFractionDigits: 1 })} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`;
}

function save(blob: Blob, name: string) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  document.body.appendChild(link);
  try { link.click(); } finally { link.remove(); window.setTimeout(() => URL.revokeObjectURL(url), 30_000); }
}

async function failure(response: Response) {
  let message = `Dışa aktarma başarısız: ${response.status}`;
  try { const payload = await response.json() as { error?: string; message?: string }; message = payload.error ?? payload.message ?? message; } catch { /* keep default */ }
  return new Error(message);
}

/**
 * Downloads EVERY SKU of the filtered catalog (not the visible page). Small results are streamed by the API from
 * one database snapshot and saved directly. Above the server's direct-download threshold (409) the export becomes a
 * background job: the page shows its progress and offers the finished file; the file is kept for a limited time.
 * Refused whole (never truncated) above the overall limit.
 */
export function CatalogSkuExport({ filters }: { filters: CatalogFilters }) {
  const [busy, setBusy] = useState<Format | null>(null);
  const [error, setError] = useState("");
  const [jobs, setJobs] = useState<ExportJob[]>([]);
  const [saving, setSaving] = useState("");
  const inFlight = useRef(false);
  const mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);

  const refresh = useCallback(async () => {
    try {
      const list = await adminGet<ExportJob[]>("catalog/skus/export-jobs");
      if (mounted.current && Array.isArray(list)) setJobs(list.slice(0, 5));
    } catch { /* the job list is optional; direct downloads keep working */ }
  }, []);

  useEffect(() => { void refresh(); }, [refresh]);
  const anyActive = jobs.some(active);
  useEffect(() => {
    if (!anyActive) return;
    const timer = window.setInterval(() => void refresh(), POLL_MS);
    return () => window.clearInterval(timer);
  }, [anyActive, refresh]);

  async function start(format: Format) {
    if (inFlight.current) return;
    inFlight.current = true; setBusy(format); setError("");
    try {
      const params = filterParams(filters); params.set("format", format);
      const response = await fetch(`/api/admin/catalog/skus/export?${params}`, { credentials: "include", cache: "no-store" });
      if (response.status === 409) {
        // Too many rows for a streamed request: queue a background job instead.
        await adminRequest<ExportJob>("catalog/skus/export-jobs", "POST", { format, ...filters });
        await refresh();
        return;
      }
      if (!response.ok) throw await failure(response);
      const blob = await response.blob();
      if (!mounted.current) return;
      save(blob, downloadName(response.headers.get("content-disposition"), `29harf-sku-katalog.${format}`));
    } catch (failed) {
      if (mounted.current) setError(failed instanceof Error ? failed.message : "Dosya hazırlanamadı. Lütfen tekrar deneyin.");
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(null);
    }
  }

  async function downloadJob(job: ExportJob) {
    if (saving) return;
    setSaving(job.id); setError("");
    try {
      const response = await fetch(`/api/admin/catalog/skus/export-jobs/${job.id}/download`, { credentials: "include", cache: "no-store" });
      if (!response.ok) throw await failure(response);
      const blob = await response.blob();
      if (mounted.current) save(blob, downloadName(response.headers.get("content-disposition"), job.fileName ?? `29harf-sku-katalog.${job.format}`));
    } catch (failed) {
      if (mounted.current) setError(failed instanceof Error ? failed.message : "Dosya indirilemedi.");
    } finally {
      if (mounted.current) setSaving("");
      void refresh();
    }
  }

  return <section className="catalog-sku-export" aria-label="Tüm SKU'ları dışa aktar" aria-busy={busy !== null}>
    <strong>Tüm SKU’ları dışa aktar</strong>
    <p className="admin-note">Uygulanan filtrelerin bütün eşleşmeleri, sayfa sınırı olmadan; her SKU ayrı satır. Barkod ve stok kontrollerinde yalnız sorunlu SKU’lar yer alır. SKU ve barkodlar metin olarak yazılır, baştaki sıfırlar korunur — Excel (.xlsx) tercih edin; CSV’yi Excel’de doğrudan açarsanız sıfırlar silinebilir. Çok büyük sonuçlar arka planda hazırlanır; hazır olunca buradan indirirsiniz ve dosya yalnız sınırlı süre saklanır.</p>
    <div className="inline-actions" role="group" aria-label="SKU dosyası biçimi">
      <button type="button" className="table-action" disabled={busy !== null} onClick={() => void start("xlsx")}>Tüm SKU’ları Excel’e aktar</button>
      <button type="button" className="table-action" disabled={busy !== null} onClick={() => void start("csv")}>Tüm SKU’ları CSV’ye aktar</button>
    </div>
    {busy && <small role="status">Dosya hazırlanıyor… Büyük kataloglarda bir süre sürebilir.</small>}
    {error && <p role="alert">{error}</p>}
    {jobs.length > 0 && <div className="catalog-export-jobs" aria-label="Arka plan dışa aktarmaları" aria-live="polite">
      <strong>Arka plan dışa aktarmaları</strong>
      <ul>{jobs.map(job => <li key={job.id} data-status={job.status}>
        <span>{job.format === "xlsx" ? "Excel" : "CSV"} · {statusText[job.status]}{job.totalRows !== null ? ` · ${job.totalRows.toLocaleString("tr-TR")} SKU` : ""}{job.status === "DONE" ? ` · ${sizeText(job.fileSize)}` : ""}</span>
        {active(job) && <progress max={100} value={job.progressPercent} aria-label={`İlerleme yüzde ${job.progressPercent}`} />}
        {active(job) && <small>%{job.progressPercent} ({job.processedRows.toLocaleString("tr-TR")} / {(job.totalRows ?? 0).toLocaleString("tr-TR")})</small>}
        {job.status === "DONE" && job.downloadable && <button type="button" className="table-action" disabled={saving === job.id} onClick={() => void downloadJob(job)}>
          {saving === job.id ? "İndiriliyor…" : "Hazır dosyayı indir"}</button>}
        {job.status === "DONE" && job.expiresAt && <small>Saklama süresi: {new Date(job.expiresAt).toLocaleString("tr-TR")}</small>}
        {job.status === "FAILED" && <small role="alert">{job.error ?? "Dosya hazırlanamadı."}</small>}
        {job.status === "EXPIRED" && <small>Dosyanın saklama süresi doldu; dışa aktarmayı yeniden başlatın.</small>}
      </li>)}</ul>
    </div>}
  </section>;
}
