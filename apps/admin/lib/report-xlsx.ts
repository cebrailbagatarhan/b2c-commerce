import { brand } from "@29harf/ui/brand";
import ExcelJS from "exceljs";
import { type AnalyticsReport, reportTimestamp } from "./analytics-report";

export async function createXlsxReport(report: AnalyticsReport): Promise<Blob> {
  const workbook = new ExcelJS.Workbook();
  workbook.creator = brand.name;
  workbook.created = report.generatedAt;
  const sheet = workbook.addWorksheet("Rapor", {
    views: [{ state: "frozen", ySplit: 5 }],
    pageSetup: { paperSize: 9, orientation: "landscape", fitToPage: true, fitToWidth: 1, fitToHeight: 0, printTitlesRow: "1:5" },
  });
  const headers = report.rows[0] ?? [];
  const count = headers.length;
  sheet.columns = headers.map((header) => ({
    width: header === "Ürün adı" ? 48 : header === "Açıklama" ? 64 : 24,
  }));
  for (const [index, value] of [report.title, report.scope, `İndirme zamanı: ${reportTimestamp(report.generatedAt)}`].entries()) {
    sheet.mergeCells(index + 1, 1, index + 1, count);
    sheet.getCell(index + 1, 1).value = index === 0 ? `${brand.name} | ${value}` : value;
    sheet.getRow(index + 1).height = index === 1 ? 32 : 26;
  }
  sheet.getCell("A1").font = { name: "Calibri", size: 18, bold: true, color: { argb: "FF382778" } };
  sheet.getCell("A2").alignment = { wrapText: true, vertical: "middle" };
  sheet.getCell("A3").font = { name: "Calibri", size: 10, color: { argb: "FF626477" } };
  report.rows.forEach((source, index) => {
    const row = sheet.getRow(index + 5);
    // Explicit scalar assignment stores strings as text, never as formulas or hyperlinks.
    row.values = source.map((value) => typeof value === "number" && !Number.isFinite(value) ? null : value ?? null);
    let lines = 1;
    source.forEach((value, columnIndex) => {
      const cell = row.getCell(columnIndex + 1);
      cell.font = { name: "Calibri", size: 11 };
      cell.alignment = { vertical: "top", wrapText: true };
      if (typeof value === "string") cell.numFmt = "@";
      else if (typeof value === "number") cell.numFmt = String(headers[columnIndex]).includes("TRY") ? "#,##0.00" : "#,##0.########";
      const width = sheet.getColumn(columnIndex + 1).width ?? 24;
      lines = Math.max(lines, String(value ?? "").split("\n").reduce((sum, line) => sum + Math.max(1, Math.ceil(line.length / (width - 2))), 0));
      if (index === 0) {
        cell.fill = { type: "pattern", pattern: "solid", fgColor: { argb: "FF382778" } };
        cell.font = { name: "Calibri", size: 11, bold: true, color: { argb: "FFFFFFFF" } };
      } else if (index % 2 === 1) cell.fill = { type: "pattern", pattern: "solid", fgColor: { argb: "FFF2EFFA" } };
    });
    row.height = index === 0 ? 60 : Math.min(409, Math.max(24, lines * 16 + 8));
  });
  sheet.autoFilter = { from: { row: 5, column: 1 }, to: { row: Math.max(5, report.rows.length + 4), column: count } };
  if (report.rows.length === 1) {
    sheet.mergeCells(6, 1, 6, count);
    sheet.getCell("A6").value = "Bu raporda kayıt bulunmuyor.";
  }
  const buffer = await workbook.xlsx.writeBuffer();
  return new Blob([new Uint8Array(buffer)], { type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" });
}
