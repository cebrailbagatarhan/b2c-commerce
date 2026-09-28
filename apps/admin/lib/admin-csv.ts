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
