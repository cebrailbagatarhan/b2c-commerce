import { brand } from "@29harf/ui/brand";
import pdfMake from "pdfmake/build/pdfmake";
import pdfFonts from "pdfmake/build/vfs_fonts";
import type { Content, TDocumentDefinitions } from "pdfmake/interfaces";
import { barcodeSvg, geometry, paginate, type LabelSettings, type PlacedLabel } from "./barcode-labels";

pdfMake.addVirtualFileSystem(pdfFonts);

const pt = (mm: number) => (mm * 72) / 25.4;

/** PDF with exact mm page sizes; the barcode SVG comes from bwip-js, text is Roboto (full Turkish coverage). */
export function labelPdfDefinition(labels: PlacedLabel[], settings: LabelSettings, title: string): TDocumentDefinitions {
  const geo = geometry(settings);
  const content: Content[] = [];
  paginate(labels, geo.perPage).forEach((page, pageIndex) => {
    content.push({ text: "", fontSize: 0.1, ...(pageIndex > 0 ? { pageBreak: "before" as const } : {}) });
    page.forEach((label, index) => {
      const cell = geo.cells[index];
      const { layout } = label;
      if (settings.border) {
        content.push({ canvas: [{ type: "rect", x: 0, y: 0, w: pt(geo.labelW), h: pt(geo.labelH), lineWidth: 0.5 }], absolutePosition: { x: pt(cell.x), y: pt(cell.y) } });
      }
      if (layout.name) {
        layout.name.lines.forEach((line, i) => content.push({
          text: line, fontSize: layout.name!.fontPt, noWrap: true,
          absolutePosition: { x: pt(cell.x + layout.name!.x), y: pt(cell.y + layout.name!.y + (i * layout.name!.h) / layout.name!.lines.length) },
        }));
      }
      content.push({
        svg: barcodeSvg(layout.symbology, layout.value, layout.bar.moduleMm, layout.bar.h),
        width: pt(layout.bar.modules * layout.bar.moduleMm), height: pt(layout.bar.h),
        absolutePosition: { x: pt(cell.x + layout.bar.symbolX), y: pt(cell.y + layout.bar.y) },
      });
      if (layout.code) {
        content.push({ columns: [{ text: layout.code.text, fontSize: layout.code.fontPt, alignment: "center", width: pt(layout.code.w) }], absolutePosition: { x: pt(cell.x + layout.code.x), y: pt(cell.y + layout.code.y) } });
      }
      if (layout.info) {
        if (layout.info.sku) content.push({ text: layout.info.sku, fontSize: layout.info.fontPt, noWrap: true, absolutePosition: { x: pt(cell.x + layout.info.x), y: pt(cell.y + layout.info.y) } });
        if (layout.info.price) {
          content.push({ columns: [{ text: layout.info.price, bold: true, fontSize: layout.info.fontPt, alignment: "right", width: pt(layout.info.w) }], absolutePosition: { x: pt(cell.x + layout.info.x), y: pt(cell.y + layout.info.y) } });
        }
      }
    });
  });
  return {
    info: { title, author: brand.name },
    pageSize: { width: pt(geo.template.pageW), height: pt(geo.template.pageH) },
    pageMargins: [0, 0, 0, 0],
    defaultStyle: { font: "Roboto", lineHeight: 1 },
    content,
  };
}

export function createLabelPdf(labels: PlacedLabel[], settings: LabelSettings, title: string): Promise<Blob> {
  return pdfMake.createPdf(labelPdfDefinition(labels, settings, title)).getBlob();
}
