export type CsvCell = string | number | null | undefined;
export type CsvRow = readonly CsvCell[];

function csvCell(value: CsvCell): string {
  if (value === null || value === undefined) return '""';
  if (typeof value === "number") {
    // Turkish Excel: no thousands separator, comma decimal separator.
    return Number.isFinite(value) ? `"${String(value).replace(".", ",")}"` : '""';
  }
  // Quotes alone do not stop spreadsheet formula evaluation. Preserve the
  // original text, but prefix potentially executable text with an apostrophe.
  const safe = /^[\s\u0000-\u001f]*[=+\-@＝＋－＠]|^[\t\r\n]/u.test(value) ? `'${value}` : value;
  return `"${safe.replaceAll('"', '""')}"`;
}

export function serializeCsv(rows: readonly CsvRow[]): string {
  // BOM preserves Turkish characters when the CSV is opened directly in Excel.
  return "\uFEFF" + rows.map((row) => row.map(csvCell).join(";")).join("\r\n") + "\r\n";
}

export function downloadCsv(name: string, rows: readonly CsvRow[]): void {
  const url = URL.createObjectURL(new Blob([serializeCsv(rows)], { type: "text/csv;charset=utf-8" }));
  const link = document.createElement("a");
  link.href = url;
  link.download = `29harf-${name}-${new Date().toISOString().replaceAll(":", "-")}.csv`;
  document.body.appendChild(link);
  try {
    link.click();
  } finally {
    link.remove();
    // Give the browser time to consume the Blob before releasing it.
    window.setTimeout(() => URL.revokeObjectURL(url), 30_000);
  }
}
