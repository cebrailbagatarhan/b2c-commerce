"use client";

import { useEffect, useRef, useState } from "react";
import { serializeCsv, type CsvRow } from "../../lib/admin-csv";
import { analyticsReport, type ReportName } from "../../lib/analytics-report";
import { downloadReportFile } from "../../lib/report-download";

type Format = "csv" | "xlsx" | "pdf";

export function ReportExportButtons({ name, rows, formats = ["csv", "xlsx", "pdf"] }: { name: ReportName; rows: () => readonly CsvRow[] | Promise<readonly CsvRow[]>; formats?: readonly Format[] }) {
  const [busy, setBusy] = useState<Format | null>(null);
  const [error, setError] = useState("");
  const inFlight = useRef(false);
  const mounted = useRef(true);
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; }; }, []);

  async function exportReport(format: Format) {
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(format);
    setError("");
    try {
      const report = analyticsReport(name, await rows());
      let blob: Blob;
      if (format === "csv") blob = new Blob([serializeCsv(report.rows)], { type: "text/csv;charset=utf-8" });
      else if (format === "xlsx") blob = await (await import("../../lib/report-xlsx")).createXlsxReport(report);
      else blob = await (await import("../../lib/report-pdf")).createPdfReport(report);
      // Route change, logout or expired-session unmount cancels a pending download.
      if (mounted.current) downloadReportFile(name, format, blob);
    } catch (failure) {
      if (mounted.current) setError(failure instanceof Error ? failure.message : "Dosya hazırlanamadı. Lütfen tekrar deneyin.");
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(null);
    }
  }
  return <div className="report-export" aria-busy={busy !== null}>
    <div className="inline-actions" role="group" aria-label="Raporu dışa aktar">
      {([["csv", "CSV indir"], ["xlsx", "Excel indir"], ["pdf", "PDF indir"]] as const).filter(([format]) => formats.includes(format)).map(([format, label]) =>
        <button key={format} type="button" className="table-action" disabled={busy !== null} onClick={() => void exportReport(format)}>{label}</button>)}
    </div>
    {busy && <small role="status">Dosya hazırlanıyor…</small>}
    {error && <p role="alert">{error}</p>}
  </div>;
}
