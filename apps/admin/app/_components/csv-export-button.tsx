"use client";

import { useState } from "react";
import { downloadCsv, type CsvRow } from "../../lib/admin-csv";

export function CsvExportButton({ name, rows }: { name: string; rows: () => readonly CsvRow[] }) {
  const [error, setError] = useState(false);
  function exportCsv() {
    setError(false);
    try {
      downloadCsv(name, rows());
    } catch {
      setError(true);
    }
  }
  return <div>
    <button type="button" className="table-action" onClick={exportCsv}>CSV indir</button>
    {error && <p role="alert">Dosya hazırlanamadı. Lütfen tekrar deneyin.</p>}
  </div>;
}
