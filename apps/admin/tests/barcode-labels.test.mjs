import assert from "node:assert/strict";
import test from "node:test";
import {
  barcodeSvg, chooseModuleWidth, chooseSymbology, dotMm, geometry, defaultSettings, gtinCheckDigit, layoutLabel,
  minModuleDots, moduleCount, pagesHtml, planPrint, sanitizeSettings, snapToDot, testSheetHtml, validateBarcode, wrapName,
  formatPriceTry, nameBlockLines, TEST_ITEMS, templateById, TEMPLATES, QUIET_MODULES,
} from "../lib/barcode-labels.ts";

test("GS1 check digit matches known codes", () => {
  assert.equal(gtinCheckDigit("400638133393"), 1); // 4006381333931
  assert.equal(gtinCheckDigit("001234567890"), 5);
  assert.equal(gtinCheckDigit("1234567"), 0); // EAN-8 12345670
});

test("EAN-13 and EAN-8 are validated for length, digits and check digit; nothing is auto-corrected", () => {
  assert.equal(validateBarcode("4006381333931", "EAN13"), null);
  assert.equal(validateBarcode("0012345678905", "EAN13"), null);
  assert.match(validateBarcode("4006381333932", "EAN13"), /kontrol hanesi hatalı.*beklenen 1/);
  assert.match(validateBarcode("400638133393", "EAN13"), /13 haneli/);
  assert.match(validateBarcode("40063813339311", "EAN13"), /13 haneli/);
  assert.match(validateBarcode("40063813339A1", "EAN13"), /yalnız rakam/);
  assert.equal(validateBarcode("12345670", "EAN8"), null);
  assert.match(validateBarcode("12345671", "EAN8"), /kontrol hanesi/);
  assert.match(validateBarcode("", "EAN13"), /boş/);
});

test("Code 128 allows printable ASCII up to 40 chars and rejects the rest", () => {
  assert.equal(validateBarcode("abc-123", "CODE128"), null);
  assert.equal(validateBarcode("a".repeat(40), "CODE128"), null);
  assert.match(validateBarcode("a".repeat(41), "CODE128"), /en fazla 40/);
  assert.match(validateBarcode("ÇŞ-1", "CODE128"), /ASCII/);
  assert.match(validateBarcode("a\tb", "CODE128"), /ASCII/);
  assert.match(validateBarcode(" abc", "CODE128"), /boşluk/);
});

test("symbology selection: exactly 13 digits -> EAN13, 8 digits -> EAN8, otherwise Code 128, override respected", () => {
  assert.equal(chooseSymbology("4006381333931"), "EAN13");
  assert.equal(chooseSymbology("12345670"), "EAN8");
  assert.equal(chooseSymbology("123456789012"), "CODE128");
  assert.equal(chooseSymbology("0012345670"), "CODE128");
  assert.equal(chooseSymbology("abc-1"), "CODE128");
  assert.equal(chooseSymbology("4006381333931", "CODE128"), "CODE128");
  // A wrong 13-digit code under AUTO is EAN13 and therefore refused, not silently downgraded.
  assert.match(validateBarcode("4006381333932", chooseSymbology("4006381333932")), /kontrol hanesi/);
});

test("module counts come from the encoder: EAN-13 95, EAN-8 67", () => {
  assert.equal(moduleCount("EAN13", "4006381333931"), 95);
  assert.equal(moduleCount("EAN8", "12345670"), 67);
  assert.equal(moduleCount("CODE128", "0012345670"), 90); // digit pairs use Code C
  assert.equal(moduleCount("CODE128", "abc-123"), 112);
});

test("dot math: module width is a whole number of printer dots", () => {
  assert.ok(Math.abs(dotMm(203) - 0.125123) < 1e-5);
  assert.ok(Math.abs(dotMm(300) - 0.084667) < 1e-5);
  assert.equal(minModuleDots(203), 2);
  assert.equal(minModuleDots(300), 3);
  assert.equal(minModuleDots(600), 6);
  for (const dpi of [203, 300, 600]) {
    for (const width of [30, 46.6, 56, 62.5, 97.6]) {
      const m = chooseModuleWidth(width, 95 + 18, dpi);
      if (!m.ok) continue;
      assert.ok(Number.isInteger(m.dots));
      assert.ok(Math.abs(m.moduleMm / dotMm(dpi) - m.dots) < 1e-9, "module = whole dots");
      assert.ok(m.moduleMm * (95 + 18) <= width + 1e-9, "fits with quiet zones");
      assert.ok(m.moduleMm >= 0.25 - 1e-9 && m.moduleMm <= 0.66 + 1e-9);
    }
  }
  // 50x30 label: inner 47.6 mm; EAN-13 + quiet = 113 modules -> 3 dots at 203 dpi = 0.3754 mm.
  const m = chooseModuleWidth(47.6, 113, 203);
  assert.deepEqual([m.ok, m.dots], [true, 3]);
  assert.ok(Math.abs(m.moduleMm - 0.37537) < 1e-4);
  // too narrow: refuse rather than print something unreadable
  const tight = chooseModuleWidth(20, 113, 203);
  assert.equal(tight.ok, false);
  assert.match(tight.error, /sığmıyor/);
  assert.ok(Math.abs(snapToDot(10, 300) / dotMm(300) - Math.round(10 / dotMm(300))) < 1e-9);
});

test("leading zeros survive in layout, svg and html", () => {
  const item = { skuId: 1, productName: "Kalem", skuCode: "000123", barcode: "0012345678905", publicPrice: 12.5 };
  const geo = geometry(defaultSettings("roll-50x30"));
  const layout = layoutLabel(geo.labelW, geo.labelH, { showName: true, showSku: true, showCode: true, showPrice: true }, item, "AUTO", 203);
  assert.equal(layout.ok, true);
  assert.equal(layout.value, "0012345678905");
  assert.equal(layout.symbology, "EAN13");
  assert.equal(layout.code.text, "0012345678905");
  assert.equal(layout.info.sku, "000123");
  assert.equal(layout.info.price, "12,50 TL");
  const settings = { ...defaultSettings("roll-50x30"), showPrice: true };
  const plan = planPrint([{ item, copies: 2, symbology: "AUTO" }], settings);
  const { html, pageCount } = pagesHtml(plan.labels, settings);
  assert.equal(pageCount, 2);
  assert.match(html, /0012345678905/);
  assert.match(html, /data-sku="000123"/);
});

test("quiet zones are inside the label and the symbol is dot aligned", () => {
  for (const id of TEMPLATES.map((t) => t.id)) {
    for (const dpi of [203, 300]) {
      const settings = { ...defaultSettings(id), dpi };
      const geo = geometry(settings);
      const item = { skuId: 1, productName: "Boyama Kalemi 12'li Ahşap Kutulu Set", skuCode: "KLM-001", barcode: "4006381333931", publicPrice: 129.9 };
      const l = layoutLabel(geo.labelW, geo.labelH, { showName: true, showSku: true, showCode: true, showPrice: true }, item, "AUTO", dpi);
      if (!l.ok) { assert.match(l.error, /sığmıyor|yetersiz/); continue; }
      const q = QUIET_MODULES.EAN13;
      assert.ok(l.bar.symbolX - q.left * l.bar.moduleMm >= 0);
      assert.ok(l.bar.symbolX + (95 + q.right) * l.bar.moduleMm <= geo.labelW + 1e-6);
      for (const cell of geo.cells) {
        const dots = (cell.x + l.bar.symbolX) / dotMm(dpi);
        assert.ok(Math.abs(dots - Math.round(dots)) < 1e-4, `${id}@${dpi} symbol starts on a page dot`);
      }
      assert.ok(l.bar.y + l.bar.h <= geo.labelH);
    }
  }
});

test("invalid EAN is refused in the print plan and never reaches the output", () => {
  const settings = defaultSettings("a4-3x8");
  const bad = { skuId: 7, productName: "Hatalı", skuCode: "X", barcode: "4006381333932", publicPrice: null };
  const good = { skuId: 8, productName: "İyi", skuCode: "Y", barcode: "4006381333931", publicPrice: null };
  const plan = planPrint([{ item: bad, copies: 1, symbology: "AUTO" }, { item: good, copies: 3, symbology: "AUTO" }], settings);
  assert.equal(plan.errors.length, 1);
  assert.equal(plan.errors[0].skuId, 7);
  assert.match(plan.errors[0].message, /kontrol hanesi/);
  assert.equal(plan.labels.length, 3);
  const empty = planPrint([{ item: { ...good, barcode: null }, copies: 1, symbology: "AUTO" }], settings);
  assert.match(empty.errors[0].message, /barkod yok/);
  assert.match(planPrint([{ item: good, copies: 0, symbology: "AUTO" }], settings).errors[0].message, /Kopya/);
  assert.match(planPrint([{ item: good, copies: 1001, symbology: "AUTO" }], settings).errors.at(-1).message, /en fazla 1000/);
});

test("A4 geometry: 3x8 and 4x10 cells are inside the page, pagination follows copies", () => {
  const g1 = geometry(defaultSettings("a4-3x8"));
  assert.deepEqual([g1.labelW, g1.labelH, g1.perPage], [65, 35, 24]);
  const g2 = geometry(defaultSettings("a4-4x10"));
  assert.deepEqual([g2.labelW, g2.labelH, g2.perPage], [48.5, 28, 40]);
  for (const g of [g1, g2]) {
    for (const c of g.cells) assert.ok(c.x + g.labelW <= 210 + 1e-6 && c.y + g.labelH <= 297 + 1e-6);
  }
  const huge = geometry({ ...defaultSettings("a4-4x10"), marginX: 40, gapX: 20 });
  assert.ok(huge.error);
  const item = { skuId: 1, productName: "A", skuCode: "S", barcode: "4006381333931", publicPrice: null };
  const settings = defaultSettings("a4-3x8");
  const plan = planPrint([{ item, copies: 25, symbology: "AUTO" }], settings);
  assert.equal(pagesHtml(plan.labels, settings).pageCount, 2);
  assert.equal(templateById("roll-58x40").pageH, 40);
});

test("sanitizeSettings rejects out of range localStorage values", () => {
  const s = sanitizeSettings({ templateId: "a4-4x10", dpi: 999, marginX: -5, marginY: "x", showPrice: true, showName: "no" });
  assert.equal(s.templateId, "a4-4x10");
  assert.equal(s.dpi, 300);
  assert.equal(s.marginX, 5);
  assert.equal(s.showPrice, true);
  assert.equal(s.showName, true);
  assert.equal(sanitizeSettings(null).templateId, "a4-3x8");
  assert.equal(sanitizeSettings({ templateId: "roll-50x30", marginX: 9 }).marginX, 0);
});

test("name wrapping truncates safely and never exceeds the limits", () => {
  assert.deepEqual(wrapName("Kısa ad", 20, 2), ["Kısa ad"]);
  const lines = wrapName("Çok uzun bir ürün adı burada devam ediyor ve bitmiyor", 16, 2);
  assert.equal(lines.length, 2);
  assert.ok(lines.every((l) => l.length <= 16));
  assert.ok(lines[1].endsWith("…"));
  const word = wrapName("X".repeat(100), 10, 2);
  assert.equal(word.length, 2);
  assert.ok(word.every((l) => l.length <= 10));
  assert.deepEqual(wrapName("   ", 10, 2), []);
});

test("HTML output escapes product names", () => {
  const settings = defaultSettings("roll-100x50");
  const item = { skuId: 1, productName: '<img src=x onerror=alert(1)> "q"', skuCode: "S<1>", barcode: "abc-123", publicPrice: null };
  const plan = planPrint([{ item, copies: 1, symbology: "AUTO" }], settings);
  const { html } = pagesHtml(plan.labels, settings);
  assert.ok(!html.includes("<img"));
  assert.match(html, /&lt;img/);
  assert.match(html, /S&lt;1&gt;/);
});

test("price formatting is tr-TR with TL, empty when unknown", () => {
  assert.equal(formatPriceTry(1299.9), "1.299,90 TL");
  assert.equal(formatPriceTry(null), "");
});

test("test sheet renders three sample symbologies and a ruler", () => {
  for (const id of ["a4-3x8", "roll-50x30"]) {
    const t = testSheetHtml(defaultSettings(id));
    assert.equal(t.error, undefined);
    assert.match(t.html, /lbl-ruler/);
    assert.equal((t.html.match(/class="lbl-bar"/g) ?? []).length, 3);
  }
  assert.equal(TEST_ITEMS.length, 3);
});

test("barcodeSvg is sized in whole-module millimetres", () => {
  const svg = barcodeSvg("EAN13", "4006381333931", 0.375, 12);
  assert.match(svg, /viewBox="0 0 95 /);
  assert.match(svg, /width="35.625mm"/);
  assert.match(svg, /height="12mm"/);
});

const shirt = (variantText) => ({ skuId: 1, productName: "Pamuklu Tişört Uzun Kollu Basic", skuCode: "TSH-1", barcode: "4006381333931", publicPrice: 10, variantText });

test("variant text gets its own last line; the product name is what gets shortened", () => {
  const content = { showName: true, showVariant: true };
  assert.deepEqual(nameBlockLines(shirt("Renk: Mavi, Beden: M"), content, 40, 2), ["Pamuklu Tişört Uzun Kollu Basic", "Renk: Mavi, Beden: M"]);
  const long = nameBlockLines(shirt("Renk: Mavi, Beden: M · 12'li kutu"), content, 20, 2);
  assert.equal(long.length, 2);
  assert.match(long[0], /…$/);
  assert.ok(long[1].startsWith("Renk: Mavi"));
  // One-line labels put the variant first so truncation cuts the name, never the variant.
  assert.deepEqual(nameBlockLines(shirt("Beden: M"), content, 45, 1), ["Beden: M · Pamuklu Tişört Uzun Kollu Basic"]);
  assert.match(nameBlockLines(shirt("Beden: M"), content, 20, 1)[0], /^Beden: M · .+…$/);
  // Without a variant text nothing changes (the name may still use every line).
  assert.deepEqual(nameBlockLines(shirt(""), content, 14, 2), wrapName("Pamuklu Tişört Uzun Kollu Basic", 14, 2));
  assert.deepEqual(nameBlockLines(shirt(null), content, 14, 2), wrapName("Pamuklu Tişört Uzun Kollu Basic", 14, 2));
});

test("name and variant switches are independent", () => {
  assert.deepEqual(nameBlockLines(shirt("Beden: M"), { showName: false, showVariant: true }, 40, 2), ["Beden: M"]);
  assert.deepEqual(nameBlockLines(shirt("Beden: M"), { showName: true, showVariant: false }, 40, 2), ["Pamuklu Tişört Uzun Kollu Basic"]);
  assert.deepEqual(nameBlockLines(shirt("Beden: M"), { showName: false, showVariant: false }, 40, 2), []);
  assert.deepEqual(nameBlockLines(shirt("Beden: M"), { showName: true, showVariant: true }, 40, 0), []);
});

test("variant text is printed on the label, in the PDF text lines and does not change labels without it", () => {
  const settings = defaultSettings("roll-58x40");
  const geo = geometry(settings);
  const withVariant = layoutLabel(geo.labelW, geo.labelH, settings, shirt("Renk: Mavi · 12'li kutu"), "AUTO", settings.dpi);
  assert.equal(withVariant.ok, true);
  assert.ok(withVariant.name.lines.some((line) => line.includes("12'li kutu")));
  const plain = layoutLabel(geo.labelW, geo.labelH, settings, shirt(null), "AUTO", settings.dpi);
  const plainNoField = layoutLabel(geo.labelW, geo.labelH, settings, { ...shirt(null), variantText: undefined }, "AUTO", settings.dpi);
  assert.deepEqual(plain, plainNoField);
  const html = pagesHtml(planPrint([{ item: shirt("Renk: Mavi & <b>"), copies: 1, symbology: "AUTO" }], settings).labels, settings).html;
  assert.match(html, /Renk: Mavi &amp; &lt;b&gt;/);
});

test("older stored settings without showVariant default to showing the variant", () => {
  assert.equal(sanitizeSettings({ templateId: "roll-50x30", showName: false }).showVariant, true);
  assert.equal(sanitizeSettings({ showVariant: false }).showVariant, false);
  assert.equal(sanitizeSettings({ showVariant: "nope" }).showVariant, true);
});
