// Round trip: encode with bwip-js (PNG, one pixel = one printer dot at the chosen module width), then decode with an
// independent decoder (zxing-wasm / ZXing-C++). Proves the label encodes the original string, leading zeros included.
import assert from "node:assert/strict";
import test from "node:test";
import bwipjs from "bwip-js";
import { PNG } from "pngjs";
import { readBarcodes } from "zxing-wasm/reader";
import { chooseModuleWidth, chooseSymbology, moduleCount, QUIET_MODULES, validateBarcode } from "../lib/barcode-labels.ts";

const BCID = { EAN13: "ean13", EAN8: "ean8", CODE128: "code128" };

async function roundTrip(value, dpi, innerWidthMm) {
  const symbology = chooseSymbology(value);
  assert.equal(validateBarcode(value, symbology), null);
  const quiet = QUIET_MODULES[symbology];
  const total = moduleCount(symbology, value) + quiet.left + quiet.right;
  const module = chooseModuleWidth(innerWidthMm, total, dpi);
  assert.equal(module.ok, true);
  // scale = whole dots per module, exactly what the printer receives.
  const png = await bwipjs.toBuffer({
    bcid: BCID[symbology], text: value, scale: module.dots, height: 12, includetext: false,
    paddingleft: quiet.left * module.dots, paddingright: quiet.right * module.dots, paddingtop: 8, paddingbottom: 8, backgroundcolor: "FFFFFF",
  });
  const image = PNG.sync.read(png);
  const results = await readBarcodes({ data: new Uint8ClampedArray(image.data), width: image.width, height: image.height, colorSpace: "srgb" }, { tryHarder: true, maxNumberOfSymbols: 1 });
  return { symbology, results, dots: module.dots };
}

for (const [label, value, expectedFormat] of [
  ["EAN-13 with leading zeros", "0012345678905", "EAN13"],
  ["EAN-13 Turkish prefix", "8690000000005", "EAN13"],
  ["EAN-13 plain", "4006381333931", "EAN13"],
  ["EAN-8", "12345670", "EAN8"],
  ["Code 128 lowercase, digits and dash", "abc-0123", "Code128"],
  ["Code 128 digits with leading zeros (Code C)", "0012345670", "Code128"],
  ["Code 128 SKU with mixed case", "KLM-001a", "Code128"],
]) {
  for (const dpi of [203, 300]) {
    test(`${label} decodes to the original value at ${dpi} dpi`, async () => {
      const { results, dots } = await roundTrip(value, dpi, 56);
      assert.equal(results.length, 1, `no symbol found (module ${dots} dots)`);
      assert.equal(results[0].text, value);
      assert.equal(results[0].format, expectedFormat);
    });
  }
}

test("the encoder library also rejects a wrong EAN-13 check digit; our validator explains it first", () => {
  assert.throws(() => bwipjs.toSVG({ bcid: "ean13", text: "4006381333932" }), /check digit/);
  assert.match(validateBarcode("4006381333932", "EAN13"), /kontrol hanesi/);
});
