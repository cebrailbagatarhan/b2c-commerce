import { brand } from "@29harf/ui/brand";
import pdfMake from "pdfmake/build/pdfmake";
import pdfFonts from "pdfmake/build/vfs_fonts";
import type { Content, TableCell, TDocumentDefinitions } from "pdfmake/interfaces";
import { type AnalyticsReport, reportTimestamp } from "./analytics-report";
import type { CsvCell } from "./admin-csv";

pdfMake.addVirtualFileSystem(pdfFonts);

function text(value: CsvCell): string {
  if (value == null || (typeof value === "number" && !Number.isFinite(value))) return "";
  return typeof value === "number" ? new Intl.NumberFormat("tr-TR", { maximumFractionDigits: 8 }).format(value) : value;
}

export async function createPdfReport(report: AnalyticsReport): Promise<Blob> {
  const isTable = report.name === "stok-talep";
  const headers = report.rows[0] ?? [];
  // Summary reports use vertical metric/value pairs so long labels stay readable.
  const source = isTable ? [
    ["SKU", "Ürün adı", "Örnek\n(gün)", "Satış\n7 gün", "Satış\n30 gün", "Stok\n(adet)", "Tahmin\n7 gün", "Günlük\ntalep", "Stok\n(gün)", "Risk", "Veri\nkalitesi"],
    ...report.rows.slice(1),
  ] : [
    ["Gösterge", "Değer"],
    ...headers.map((header, index) => [header, report.rows[1]?.[index]]),
  ];
  const body: TableCell[][] = source.map((row, rowIndex) => row.map((value) => ({
    text: text(value),
    bold: rowIndex === 0,
    color: rowIndex === 0 ? "#ffffff" : "#202035",
    fillColor: rowIndex === 0 ? "#382778" : rowIndex % 2 ? "#f2effa" : "#ffffff",
    wordBreak: rowIndex === 0 ? "normal" : "break-all",
    margin: [0, 4, 0, 4],
  })));
  const content: Content[] = [
    { text: report.title, fontSize: 22, bold: true, color: "#382778", margin: [0, 0, 0, 10] },
    { text: report.scope, fontSize: 10, color: "#626477", margin: [0, 0, 0, 6] },
    { text: `İndirme zamanı: ${reportTimestamp(report.generatedAt)}`, fontSize: 9, color: "#626477", margin: [0, 0, 0, 16] },
  ];
  if (isTable && report.rows.length === 1) content.push({ text: "Bu raporda kayıt bulunmuyor.", margin: [0, 0, 0, 12] });
  content.push({
    table: { headerRows: 1, widths: isTable ? [50, "*", 32, 36, 36, 36, 42, 46, 46, 49, 57] : [220, "*"], body },
    layout: {
      hLineWidth: () => 0.5, vLineWidth: () => 0,
      hLineColor: () => "#dfd9ed",
      paddingLeft: () => 4, paddingRight: () => 4,
    },
  });
  const definition: TDocumentDefinitions = {
    info: { title: `${brand.name} - ${report.title}`, author: brand.name },
    pageSize: "A4", pageOrientation: isTable ? "landscape" : "portrait",
    pageMargins: [32, 54, 32, 42],
    defaultStyle: { font: "Roboto", fontSize: isTable ? 8 : 11, lineHeight: 1.15 },
    header: { text: `${brand.name.toLocaleUpperCase("tr-TR")}  |  YÖNETİM RAPORU`, fontSize: 10, bold: true, color: "#5140b8", margin: [32, 22, 32, 0] },
    footer: (page, total) => ({ text: `${brand.name} | ${report.title} | ${page} / ${total}`, alignment: "right", color: "#626477", fontSize: 9, margin: [32, 12, 32, 0] }),
    content,
  };
  return pdfMake.createPdf(definition).getBlob();
}
