// Barcode label logic (K2). Bars are produced by the vetted bwip-js encoder (Barcode Writer in Pure
// PostScript); this file never draws bars itself. It only validates input, picks module sizes that land on
// whole printer dots and positions text/barcode boxes in millimetres.
//
// Keep this file free of imports other than bwip-js and avoid non-erasable TypeScript syntax (enums,
// namespaces, parameter properties): node --test runs it directly through Node's type stripping.
import bwipjs from "bwip-js/browser";

export type Symbology = "EAN13" | "EAN8" | "CODE128";
export type SymbologyChoice = Symbology | "AUTO";
export const SYMBOLOGY_LABELS: Record<Symbology, string> = { EAN13: "EAN-13", EAN8: "EAN-8", CODE128: "Code 128" };
const BCID: Record<Symbology, string> = { EAN13: "ean13", EAN8: "ean8", CODE128: "code128" };

export const CODE128_MAX_LENGTH = 40;
/** Quiet zone (modules) left/right of the symbol: GS1 General Specifications for EAN, 10X for Code 128. */
export const QUIET_MODULES: Record<Symbology, { left: number; right: number }> = {
  EAN13: { left: 11, right: 7 },
  EAN8: { left: 7, right: 7 },
  CODE128: { left: 10, right: 10 },
};

// ---------------------------------------------------------------------------------------------------------
// Validation. Codes are strings everywhere: "0012345670" must never become 12345670.

export function gtinCheckDigit(body: string): number {
  // GS1: from the rightmost body digit, weights alternate 3,1,3,1...
  let sum = 0;
  for (let i = 0; i < body.length; i += 1) {
    const digit = body.charCodeAt(body.length - 1 - i) - 48;
    sum += digit * (i % 2 === 0 ? 3 : 1);
  }
  return (10 - (sum % 10)) % 10;
}

/** Returns a Turkish error message, or null when the value may be printed in this symbology. */
export function validateBarcode(value: string, symbology: Symbology): string | null {
  if (typeof value !== "string" || value.length === 0) return "Barkod boş; etiket basılamaz.";
  if (symbology === "EAN13" || symbology === "EAN8") {
    const length = symbology === "EAN13" ? 13 : 8;
    const name = SYMBOLOGY_LABELS[symbology];
    if (!/^[0-9]+$/.test(value)) return `${name} yalnız rakam içerebilir.`;
    if (value.length !== length) return `${name} tam ${length} haneli olmalıdır (girilen: ${value.length}).`;
    const expected = gtinCheckDigit(value.slice(0, -1));
    const given = value.charCodeAt(value.length - 1) - 48;
    if (expected !== given) {
      return `${name} kontrol hanesi hatalı (girilen ${given}, beklenen ${expected}). Barkod kendiliğinden düzeltilmez; kaynağını kontrol edin ya da Code 128 seçin.`;
    }
    return null;
  }
  if (value.length > CODE128_MAX_LENGTH) return `Code 128 en fazla ${CODE128_MAX_LENGTH} karakter basar (girilen: ${value.length}).`;
  if (value !== value.trim()) return "Code 128 değerinin başında veya sonunda boşluk olamaz.";
  for (let i = 0; i < value.length; i += 1) {
    const code = value.charCodeAt(i);
    if (code < 0x20 || code > 0x7e) return "Code 128 yalnız ASCII yazdırılabilir karakterleri (harf, rakam, işaret) destekler; Türkçe harf veya kontrol karakteri yok.";
  }
  return null;
}

/** AUTO: exactly 13 digits -> EAN-13, exactly 8 digits -> EAN-8, anything else -> Code 128. */
export function chooseSymbology(value: string, choice: SymbologyChoice = "AUTO"): Symbology {
  if (choice !== "AUTO") return choice;
  if (/^[0-9]{13}$/.test(value)) return "EAN13";
  if (/^[0-9]{8}$/.test(value)) return "EAN8";
  return "CODE128";
}

// ---------------------------------------------------------------------------------------------------------
// Encoder access (module count comes from the library's own encoding, not a formula of ours).

/** Number of modules (narrow bars) in the symbol itself, without quiet zones. Value must be valid. */
export function moduleCount(symbology: Symbology, value: string): number {
  const encoded = bwipjs.raw({ bcid: BCID[symbology], text: value }) as Array<{ sbs: number[] }>;
  return encoded[0].sbs.reduce((sum, width) => sum + width, 0);
}

/**
 * SVG for the symbol only, sized in millimetres. The viewBox is the exact module count so one SVG unit equals
 * one module; width = modules * moduleMm. Bars come from bwip-js; we only set the physical size.
 */
export function barcodeSvg(symbology: Symbology, value: string, moduleMm: number, heightMm: number): string {
  const modules = moduleCount(symbology, value);
  const raw = bwipjs.toSVG({ bcid: BCID[symbology], text: value, scale: 1, height: 10, includetext: false });
  const heightUnits = /viewBox="0 0 [\d.]+ ([\d.]+)"/.exec(raw)?.[1] ?? "29";
  const widthMm = round3(modules * moduleMm);
  return raw.replace(
    /<svg viewBox="[^"]*"/,
    `<svg viewBox="0 0 ${modules} ${heightUnits}" width="${widthMm}mm" height="${round3(heightMm)}mm" preserveAspectRatio="none" shape-rendering="crispEdges"`,
  );
}

// ---------------------------------------------------------------------------------------------------------
// Printer dot math.
//
// A printer addresses dots of 25.4/dpi mm: 203 dpi -> 0.12512 mm, 300 dpi -> 0.08467 mm. A bar module that is
// not a whole number of dots is rendered 1 dot wide or narrow depending on its position, which breaks the
// 1:2:3:4 bar ratio and the decoder's tolerance. So the module width is always dots * 25.4/dpi and the symbol
// starts on a dot boundary. 203 and 300 dpi have no common grid; choose the printer's dpi in the settings.
// Smallest readable module: 0.25 mm (2 dots at 203 dpi = 0.2502 mm, 3 dots at 300 dpi = 0.254 mm).

export const SUPPORTED_DPI = [203, 300, 600] as const;
export const MIN_MODULE_MM = 0.25;
export const MAX_MODULE_MM = 0.66;
const EPS = 1e-9;

export function dotMm(dpi: number): number {
  return 25.4 / dpi;
}
export function round6(value: number): number {
  return Math.round(value * 1e6) / 1e6;
}
export function round3(value: number): number {
  return Math.round(value * 1000) / 1000;
}
export function snapToDot(mm: number, dpi: number): number {
  const dot = dotMm(dpi);
  return Math.round(mm / dot) * dot;
}
export function minModuleDots(dpi: number): number {
  return Math.ceil(MIN_MODULE_MM / dotMm(dpi) - 1e-6);
}

export type ModuleChoice = { ok: true; dots: number; moduleMm: number } | { ok: false; error: string };

/** Widest whole-dot module such that modules + quiet zones fit availableMm; capped at MAX_MODULE_MM. */
export function chooseModuleWidth(availableMm: number, totalModules: number, dpi: number): ModuleChoice {
  const dot = dotMm(dpi);
  const minDots = minModuleDots(dpi);
  const maxDots = Math.max(minDots, Math.floor(MAX_MODULE_MM / dot + EPS));
  const fitDots = Math.floor(availableMm / (totalModules * dot) + EPS);
  if (fitDots < minDots) {
    const neededMm = round3(totalModules * minDots * dot);
    return { ok: false, error: `Bu kod ${dpi} dpi'da okunur boyutta sığmıyor: sessiz bölgelerle en az ${neededMm} mm genişlik gerekir, etikette ${round3(availableMm)} mm var. Daha geniş etiket, daha kısa kod veya daha yüksek dpi seçin.` };
  }
  const dots = Math.min(fitDots, maxDots);
  return { ok: true, dots, moduleMm: dots * dot };
}

// ---------------------------------------------------------------------------------------------------------
// Text helpers.

export function formatPriceTry(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return "";
  return `${new Intl.NumberFormat("tr-TR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(value)} TL`;
}

/** Word wrap into at most maxLines lines of maxChars; the last line ends with … when text was cut. */
export function wrapName(name: string, maxChars: number, maxLines: number): string[] {
  const words = name.replace(/\s+/g, " ").trim().split(" ").filter(Boolean);
  const chars = Math.max(1, Math.floor(maxChars));
  const lines: string[] = [];
  let current = "";
  let cut = false;
  for (let word of words) {
    while (word.length > chars) {
      // A single word longer than a line is split hard so it cannot overflow the label.
      if (current) { lines.push(current); current = ""; }
      lines.push(word.slice(0, chars));
      word = word.slice(chars);
      if (lines.length >= maxLines) { cut = true; break; }
    }
    if (cut) break;
    if (!word) continue;
    if (!current) current = word;
    else if (current.length + 1 + word.length <= chars) current += ` ${word}`;
    else { lines.push(current); current = word; }
    if (lines.length >= maxLines) { cut = true; current = ""; break; }
  }
  if (!cut && current) lines.push(current);
  if (lines.length > maxLines) { lines.length = maxLines; cut = true; }
  if (lines.length === 0) return [];
  if (cut || lines.length === maxLines && words.join(" ").length > lines.join(" ").length) {
    const last = lines[lines.length - 1];
    lines[lines.length - 1] = (last.length >= chars ? last.slice(0, chars - 1) : last).replace(/[\s.,;:-]+$/, "") + "…";
  }
  return lines;
}

export function truncate(text: string, maxChars: number): string {
  const chars = Math.max(1, Math.floor(maxChars));
  return text.length <= chars ? text : `${text.slice(0, chars - 1)}…`;
}

// ---------------------------------------------------------------------------------------------------------
// Templates.

export type TemplateId = "a4-3x8" | "a4-4x10" | "roll-50x30" | "roll-58x40" | "roll-100x50";
export type Template = {
  id: TemplateId;
  name: string;
  kind: "sheet" | "roll";
  /** Page size in mm. For rolls the page is exactly one label. */
  pageW: number;
  pageH: number;
  cols: number;
  rows: number;
  defaultMarginX: number;
  defaultMarginY: number;
  defaultGapX: number;
  defaultGapY: number;
  defaultDpi: number;
};

export const TEMPLATES: Template[] = [
  { id: "a4-3x8", name: "A4 tabaka 3 × 8 (24 etiket)", kind: "sheet", pageW: 210, pageH: 297, cols: 3, rows: 8, defaultMarginX: 5, defaultMarginY: 8.5, defaultGapX: 2.5, defaultGapY: 0, defaultDpi: 300 },
  { id: "a4-4x10", name: "A4 tabaka 4 × 10 (40 etiket)", kind: "sheet", pageW: 210, pageH: 297, cols: 4, rows: 10, defaultMarginX: 5, defaultMarginY: 8.5, defaultGapX: 2, defaultGapY: 0, defaultDpi: 300 },
  { id: "roll-50x30", name: "Termal rulo 50 × 30 mm", kind: "roll", pageW: 50, pageH: 30, cols: 1, rows: 1, defaultMarginX: 0, defaultMarginY: 0, defaultGapX: 0, defaultGapY: 0, defaultDpi: 203 },
  { id: "roll-58x40", name: "Termal rulo 58 × 40 mm", kind: "roll", pageW: 58, pageH: 40, cols: 1, rows: 1, defaultMarginX: 0, defaultMarginY: 0, defaultGapX: 0, defaultGapY: 0, defaultDpi: 203 },
  { id: "roll-100x50", name: "Termal rulo 100 × 50 mm", kind: "roll", pageW: 100, pageH: 50, cols: 1, rows: 1, defaultMarginX: 0, defaultMarginY: 0, defaultGapX: 0, defaultGapY: 0, defaultDpi: 203 },
];

export type LabelSettings = {
  templateId: TemplateId;
  dpi: number;
  marginX: number;
  marginY: number;
  gapX: number;
  gapY: number;
  showName: boolean;
  showVariant: boolean;
  showSku: boolean;
  showCode: boolean;
  showPrice: boolean;
  border: boolean;
};

export function defaultSettings(templateId: TemplateId = "a4-3x8"): LabelSettings {
  const t = templateById(templateId);
  return { templateId, dpi: t.defaultDpi, marginX: t.defaultMarginX, marginY: t.defaultMarginY, gapX: t.defaultGapX, gapY: t.defaultGapY, showName: true, showVariant: true, showSku: true, showCode: true, showPrice: false, border: false };
}

export function templateById(id: string): Template {
  return TEMPLATES.find((t) => t.id === id) ?? TEMPLATES[0];
}

/** Untrusted (localStorage) input -> valid settings; anything out of range falls back to the template default. */
export function sanitizeSettings(input: unknown): LabelSettings {
  const raw = (input && typeof input === "object" ? input : {}) as Record<string, unknown>;
  const template = templateById(typeof raw.templateId === "string" ? raw.templateId : "");
  const base = defaultSettings(template.id);
  const num = (value: unknown, fallback: number, min: number, max: number) =>
    typeof value === "number" && Number.isFinite(value) && value >= min && value <= max ? value : fallback;
  const flag = (value: unknown, fallback: boolean) => (typeof value === "boolean" ? value : fallback);
  return {
    templateId: template.id,
    dpi: typeof raw.dpi === "number" && (SUPPORTED_DPI as readonly number[]).includes(raw.dpi) ? raw.dpi : base.dpi,
    marginX: template.kind === "sheet" ? num(raw.marginX, base.marginX, 0, 40) : 0,
    marginY: template.kind === "sheet" ? num(raw.marginY, base.marginY, 0, 40) : 0,
    gapX: template.kind === "sheet" ? num(raw.gapX, base.gapX, 0, 20) : 0,
    gapY: template.kind === "sheet" ? num(raw.gapY, base.gapY, 0, 20) : 0,
    showName: flag(raw.showName, base.showName),
    showVariant: flag(raw.showVariant, base.showVariant),
    showSku: flag(raw.showSku, base.showSku),
    showCode: flag(raw.showCode, base.showCode),
    showPrice: flag(raw.showPrice, base.showPrice),
    border: flag(raw.border, base.border),
  };
}

export type Geometry = {
  template: Template;
  labelW: number;
  labelH: number;
  perPage: number;
  /** Top-left of each cell on a page, in mm. */
  cells: { x: number; y: number }[];
  warnings: string[];
  error?: string;
};

export function geometry(settings: LabelSettings): Geometry {
  const template = templateById(settings.templateId);
  const warnings: string[] = [];
  if (template.kind === "roll") {
    return { template, labelW: template.pageW, labelH: template.pageH, perPage: 1, cells: [{ x: 0, y: 0 }], warnings };
  }
  const labelW = round3((template.pageW - 2 * settings.marginX - (template.cols - 1) * settings.gapX) / template.cols);
  const labelH = round3((template.pageH - 2 * settings.marginY - (template.rows - 1) * settings.gapY) / template.rows);
  const cells: { x: number; y: number }[] = [];
  if (labelW < 20 || labelH < 12) {
    return { template, labelW, labelH, perPage: template.cols * template.rows, cells, warnings, error: `Kenar boşlukları etiketi çok küçültüyor (${labelW} × ${labelH} mm). Boşlukları azaltın.` };
  }
  for (let row = 0; row < template.rows; row += 1) {
    for (let col = 0; col < template.cols; col += 1) {
      // Cell origins sit on the printer's dot grid so the barcode inside can be dot aligned on the page too.
      cells.push({ x: round6(snapToDot(settings.marginX + col * (labelW + settings.gapX), settings.dpi)), y: round6(snapToDot(settings.marginY + row * (labelH + settings.gapY), settings.dpi)) });
    }
  }
  if (settings.marginX < 4 || settings.marginY < 4) warnings.push("Kenar boşluğu 4 mm'den az: çoğu masaüstü yazıcı kağıdın kenarını basamaz, etiketler kesilebilir.");
  return { template, labelW, labelH, perPage: cells.length, cells, warnings };
}

// ---------------------------------------------------------------------------------------------------------
// One label.

export type LabelItem = {
  skuId: number;
  productName: string;
  skuCode: string;
  barcode: string | null;
  publicPrice: number | null;
  /** Option combination and pack ("Renk: Mavi, Beden: M · 12'li kutu"); empty for a plain single-variant item. */
  variantText?: string | null;
};
export type LabelContent = Pick<LabelSettings, "showName" | "showVariant" | "showSku" | "showCode" | "showPrice">;

/**
 * Text lines of the name block. With a variant text the variant always gets its own last line (so a long product name
 * can never push it out); on a one-line label the variant comes first and the product name is what gets cut.
 */
export function nameBlockLines(item: LabelItem, content: Pick<LabelContent, "showName" | "showVariant">, maxChars: number, maxLines: number): string[] {
  if (maxLines < 1) return [];
  const variant = content.showVariant ? (item.variantText ?? "").replace(/\s+/g, " ").trim() : "";
  const name = content.showName ? item.productName : "";
  if (variant && name) {
    return maxLines >= 2
      ? [...wrapName(name, maxChars, maxLines - 1), truncate(variant, Math.floor(maxChars))]
      : [truncate(`${variant} · ${name}`, Math.floor(maxChars))];
  }
  if (variant) return [truncate(variant, Math.floor(maxChars))];
  return name ? wrapName(name, maxChars, maxLines) : [];
}
export type Box = { x: number; y: number; w: number; h: number };
export type LabelLayout =
  | { ok: false; error: string }
  | {
      ok: true;
      symbology: Symbology;
      value: string;
      bar: Box & { moduleMm: number; moduleDots: number; modules: number; symbolX: number; quietLeftMm: number; quietRightMm: number };
      name: (Box & { lines: string[]; fontPt: number }) | null;
      code: (Box & { text: string; fontPt: number }) | null;
      info: (Box & { sku: string; price: string; fontPt: number }) | null;
    };

const PT_MM = 25.4 / 72;
const PAD_MM = 1.2;
const GAP_MM = 0.5;
const AVG_CHAR_EM = 0.55;

export function layoutLabel(
  labelW: number,
  labelH: number,
  content: LabelContent,
  item: LabelItem,
  choice: SymbologyChoice,
  dpi: number,
): LabelLayout {
  const value = item.barcode ?? "";
  if (!value) return { ok: false, error: "Bu SKU'da barkod yok; etiket basılamaz." };
  const symbology = chooseSymbology(value, choice);
  const invalid = validateBarcode(value, symbology);
  if (invalid) return { ok: false, error: invalid };

  const innerW = labelW - 2 * PAD_MM;
  const innerH = labelH - 2 * PAD_MM;
  const big = innerW >= 55;
  const namePt = big ? 8.5 : 7;
  const infoPt = big ? 8 : 6.5;
  const codePt = big ? 7.5 : 6;
  const price = content.showPrice ? formatPriceTry(item.publicPrice) : "";
  const hasInfo = (content.showSku && !!item.skuCode) || !!price;
  const infoH = hasInfo ? infoPt * PT_MM * 1.25 : 0;
  const codeH = content.showCode ? codePt * PT_MM * 1.25 : 0;
  const lineH = namePt * PT_MM * 1.2;

  const modules = moduleCount(symbology, value);
  const quiet = QUIET_MODULES[symbology];
  const total = modules + quiet.left + quiet.right;
  const choiceModule = chooseModuleWidth(innerW, total, dpi);
  if (!choiceModule.ok) return { ok: false, error: choiceModule.error };

  const charW = (pt: number) => pt * PT_MM * AVG_CHAR_EM;
  let nameLines: string[] = [];
  let maxNameLines = content.showName || content.showVariant ? (labelH >= 26 ? 2 : 1) : 0;
  let barH = 0;
  for (;;) {
    nameLines = nameBlockLines(item, content, innerW / charW(namePt), maxNameLines);
    const blocks = (nameLines.length ? 1 : 0) + 1 + (codeH ? 1 : 0) + (infoH ? 1 : 0);
    barH = innerH - nameLines.length * lineH - codeH - infoH - GAP_MM * (blocks - 1);
    if (barH >= 7 || maxNameLines === 0) break;
    maxNameLines -= 1;
  }
  barH = Math.min(barH, 20);
  if (barH < 5) return { ok: false, error: `Etiket yüksekliği (${round3(labelH)} mm) seçilen içerik için yetersiz; ad/fiyat/SKU satırlarını azaltın.` };

  const dot = dotMm(dpi);
  let y = PAD_MM;
  const name = nameLines.length
    ? { x: PAD_MM, y, w: innerW, h: nameLines.length * lineH, lines: nameLines, fontPt: namePt }
    : null;
  if (name) y += name.h + GAP_MM;
  const totalW = total * choiceModule.moduleMm;
  const barX = PAD_MM + Math.max(0, (innerW - totalW) / 2);
  // The symbol starts on a printer-dot boundary measured from the label origin (labels start dot-aligned).
  const symbolX = snapToDot(barX + quiet.left * choiceModule.moduleMm, dpi);
  const bar = {
    x: round6(symbolX - quiet.left * choiceModule.moduleMm),
    y: round3(y),
    w: round3(totalW),
    h: round3(Math.round(barH / dot) * dot),
    moduleMm: choiceModule.moduleMm,
    moduleDots: choiceModule.dots,
    modules,
    symbolX: round6(symbolX),
    quietLeftMm: round3(quiet.left * choiceModule.moduleMm),
    quietRightMm: round3(quiet.right * choiceModule.moduleMm),
  };
  y += bar.h + GAP_MM;
  const code = codeH ? { x: PAD_MM, y: round3(y), w: innerW, h: round3(codeH), text: value, fontPt: codePt } : null;
  if (code) y += codeH + GAP_MM;
  let info: (Box & { sku: string; price: string; fontPt: number }) | null = null;
  if (infoH) {
    const priceChars = price.length;
    const skuChars = Math.max(3, Math.floor(innerW / charW(infoPt)) - priceChars - (priceChars ? 1 : 0));
    info = { x: PAD_MM, y: round3(labelH - PAD_MM - infoH), w: innerW, h: round3(infoH), sku: content.showSku ? truncate(item.skuCode, skuChars) : "", price, fontPt: infoPt };
  }
  return { ok: true, symbology, value, bar, name: name && { ...name, x: round3(name.x), y: round3(name.y), w: round3(name.w), h: round3(name.h) }, code, info };
}

// ---------------------------------------------------------------------------------------------------------
// Print list.

export const MAX_LABELS = 1000;
export type PrintEntry = { item: LabelItem; copies: number; symbology: SymbologyChoice };
export type PlacedLabel = { entry: PrintEntry; layout: LabelLayout & { ok: true } };

/** Expand copies. Refuses (returns errors) instead of dropping labels silently. */
export function planPrint(entries: PrintEntry[], settings: LabelSettings): { labels: PlacedLabel[]; errors: { skuId: number; message: string }[]; total: number; geometryError?: string } {
  const geo = geometry(settings);
  if (geo.error) return { labels: [], errors: [], total: 0, geometryError: geo.error };
  const errors: { skuId: number; message: string }[] = [];
  const labels: PlacedLabel[] = [];
  let total = 0;
  for (const entry of entries) {
    const copies = Number.isInteger(entry.copies) && entry.copies >= 1 ? entry.copies : 0;
    if (copies === 0) { errors.push({ skuId: entry.item.skuId, message: "Kopya adedi 1 veya daha büyük bir tam sayı olmalı." }); continue; }
    const layout = layoutLabel(geo.labelW, geo.labelH, settings, entry.item, entry.symbology, settings.dpi);
    if (!layout.ok) { errors.push({ skuId: entry.item.skuId, message: layout.error }); continue; }
    total += copies;
    if (total <= MAX_LABELS) for (let i = 0; i < copies; i += 1) labels.push({ entry, layout });
  }
  if (total > MAX_LABELS) {
    errors.push({ skuId: 0, message: `Tek seferde en fazla ${MAX_LABELS} etiket basılır (şimdi ${total}).` });
    return { labels: [], errors, total };
  }
  return { labels, errors, total };
}

export function paginate<T>(labels: T[], perPage: number): T[][] {
  const pages: T[][] = [];
  for (let i = 0; i < labels.length; i += perPage) pages.push(labels.slice(i, i + perPage));
  return pages;
}

// ---------------------------------------------------------------------------------------------------------
// HTML output (preview and print use the same markup, so what is previewed is what prints).

function esc(text: string): string {
  return text.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c] as string);
}
const mm = (value: number) => `${round3(value)}mm`;

export function labelHtml(label: PlacedLabel, cell: { x: number; y: number }, geo: Geometry, settings: LabelSettings): string {
  const { layout, entry } = label;
  const parts: string[] = [];
  if (layout.name) {
    parts.push(`<div class="lbl-t lbl-name" style="left:${mm(layout.name.x)};top:${mm(layout.name.y)};width:${mm(layout.name.w)};height:${mm(layout.name.h)};font-size:${layout.name.fontPt}pt;line-height:${mm(layout.name.h / layout.name.lines.length)}">${layout.name.lines.map((line) => `<span>${esc(line)}</span>`).join("")}</div>`);
  }
  const svg = barcodeSvg(layout.symbology, layout.value, layout.bar.moduleMm, layout.bar.h);
  parts.push(`<div class="lbl-bar" data-symbology="${layout.symbology}" data-module-dots="${layout.bar.moduleDots}" style="left:${mm(layout.bar.symbolX)};top:${mm(layout.bar.y)};width:${mm(layout.bar.modules * layout.bar.moduleMm)};height:${mm(layout.bar.h)}">${svg}</div>`);
  if (layout.code) {
    parts.push(`<div class="lbl-t lbl-code" style="left:${mm(layout.code.x)};top:${mm(layout.code.y)};width:${mm(layout.code.w)};font-size:${layout.code.fontPt}pt">${esc(layout.code.text)}</div>`);
  }
  if (layout.info) {
    parts.push(`<div class="lbl-t lbl-info" style="left:${mm(layout.info.x)};top:${mm(layout.info.y)};width:${mm(layout.info.w)};font-size:${layout.info.fontPt}pt"><span>${esc(layout.info.sku)}</span><b>${esc(layout.info.price)}</b></div>`);
  }
  return `<div class="lbl" data-sku="${esc(entry.item.skuCode)}" style="left:${mm(cell.x)};top:${mm(cell.y)};width:${mm(geo.labelW)};height:${mm(geo.labelH)}${settings.border ? ";outline:0.2mm solid #000" : ""}">${parts.join("")}</div>`;
}

export function pagesHtml(labels: PlacedLabel[], settings: LabelSettings): { html: string; pageCount: number; geo: Geometry } {
  const geo = geometry(settings);
  const pages = paginate(labels, geo.perPage);
  const html = pages
    .map((page, index) => `<section class="lbl-page" data-page="${index + 1}" style="width:${mm(geo.template.pageW)};height:${mm(geo.template.pageH)}">${page.map((label, i) => labelHtml(label, geo.cells[i], geo, settings)).join("")}</section>`)
    .join("");
  return { html, pageCount: pages.length, geo };
}

export function labelCss(geo: Geometry): string {
  return `
.lbl-page{position:relative;box-sizing:border-box;background:#fff;color:#000;overflow:hidden;page-break-after:always;break-after:page}
.lbl-page:last-child{page-break-after:auto;break-after:auto}
.lbl{position:absolute;box-sizing:border-box;overflow:hidden;font-family:Arial,Helvetica,sans-serif;background:#fff;color:#000}
.lbl-t{position:absolute;white-space:nowrap;overflow:hidden}
.lbl-name span{display:block;overflow:hidden}
.lbl-code{text-align:center;letter-spacing:.1em;font-variant-numeric:tabular-nums}
.lbl-info{display:flex;justify-content:space-between;gap:1mm}
.lbl-info b{font-weight:700}
.lbl-bar{position:absolute}
.lbl-rule{position:absolute;height:0;border-top:.3mm solid #000}
.lbl-ruler i{position:absolute;width:0;height:2mm;border-left:.3mm solid #000}
.lbl-bar svg{display:block}
@page{size:${geo.template.pageW}mm ${geo.template.pageH}mm;margin:0}
`;
}

/** `nonce` is the page's CSP nonce: a srcdoc frame inherits the policy, so its <style> needs it too. */
export function printDocument(innerHtml: string, geo: Geometry, title: string, nonce = ""): string {
  const nonceAttr = /^[A-Za-z0-9+/=_-]+$/.test(nonce) ? ` nonce="${nonce}"` : "";
  return `<!doctype html><html lang="tr"><head><meta charset="utf-8"><title>${esc(title)}</title><style${nonceAttr}>html,body{margin:0;padding:0;background:#fff}${labelCss(geo)}</style></head><body>${innerHtml}</body></html>`;
}

// ---------------------------------------------------------------------------------------------------------
// Test sheet: lets the shop verify the printer scale, quiet zones and scanner with a known-valid sample.

/** Sample codes are fixed, valid per their symbology, and clearly not products. */
export const TEST_ITEMS: LabelItem[] = [
  { skuId: -1, productName: "TEST ETİKETİ – ürün değildir", skuCode: "TEST-EAN13", barcode: "0012345678905", publicPrice: null },
  { skuId: -2, productName: "TEST ETİKETİ – ürün değildir", skuCode: "TEST-EAN8", barcode: "12345670", publicPrice: null },
  { skuId: -3, productName: "TEST ETİKETİ – ürün değildir", skuCode: "TEST-C128", barcode: "Test-abc-0123", publicPrice: null },
];

/** Ruler cell: a line with 10 mm ticks. If it measures its stated length with a ruler, printing is at 100% scale. */
export function rulerHtml(cell: { x: number; y: number }, geo: Geometry): string {
  const len = Math.floor(Math.min(40, geo.labelW - 6) / 10) * 10;
  const mid = geo.labelH / 2;
  const ticks = Array.from({ length: len / 10 + 1 }, (_, i) => `<i style="left:${mm(3 + i * 10)};top:${mm(mid - 1)}"></i>`).join("");
  return `<div class="lbl lbl-ruler" style="left:${mm(cell.x)};top:${mm(cell.y)};width:${mm(geo.labelW)};height:${mm(geo.labelH)}"><div class="lbl-t" style="left:${mm(3)};top:${mm(1.5)};font-size:6pt">Cetvel: çizgi ${len} mm olmalı</div><div class="lbl-rule" style="left:${mm(3)};top:${mm(mid)};width:${mm(len)}"></div>${ticks}</div>`;
}

/** Test pages: one label per sample symbology followed by the ruler cell (own page on rolls). */
export function testSheetHtml(settings: LabelSettings): { html: string; pageCount: number; geo: Geometry; error?: string } {
  const geo = geometry(settings);
  if (geo.error) return { html: "", pageCount: 0, geo, error: geo.error };
  const labels: PlacedLabel[] = [];
  for (const item of TEST_ITEMS) {
    const layout = layoutLabel(geo.labelW, geo.labelH, { showName: true, showVariant: false, showSku: true, showCode: true, showPrice: false }, item, "AUTO", settings.dpi);
    if (!layout.ok) return { html: "", pageCount: 0, geo, error: layout.error };
    labels.push({ entry: { item, copies: 1, symbology: "AUTO" }, layout });
  }
  const pages = paginate(labels, geo.perPage);
  const rendered = pages.map((page) => page.map((label, i) => labelHtml(label, geo.cells[i], geo, settings)).join(""));
  const lastCount = pages[pages.length - 1].length;
  if (geo.template.kind === "sheet" && lastCount < geo.perPage) rendered[rendered.length - 1] += rulerHtml(geo.cells[lastCount], geo);
  else rendered.push(rulerHtml(geo.cells[0], geo));
  const html = rendered.map((inner, index) => `<section class="lbl-page" data-page="${index + 1}" style="width:${mm(geo.template.pageW)};height:${mm(geo.template.pageH)}">${inner}</section>`).join("");
  return { html, pageCount: rendered.length, geo };
}
