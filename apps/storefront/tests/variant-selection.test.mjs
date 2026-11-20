import { test } from "node:test";
import assert from "node:assert/strict";
import { buildVariantUrl, resolveInitialVariantSku } from "../lib/variant-selection.ts";

const variants = [
  { skuCode: "SKU-001", stockQuantity: 0 },
  { skuCode: "SKU-002", stockQuantity: 5 },
  { skuCode: "SKU-003", stockQuantity: 2 },
];

test("without requested SKU, selects first in-stock variant", () => {
  assert.equal(resolveInitialVariantSku(variants, "FALLBACK", undefined), "SKU-002");
  assert.equal(resolveInitialVariantSku(variants, "FALLBACK", "   "), "SKU-002");
});

test("requested SKU selects matching variant including out-of-stock or secondary variants", () => {
  assert.equal(resolveInitialVariantSku(variants, "FALLBACK", "SKU-003"), "SKU-003");
  assert.equal(resolveInitialVariantSku(variants, "FALLBACK", "SKU-001"), "SKU-001");
  assert.equal(resolveInitialVariantSku(variants, "FALLBACK", " sku-003 "), "SKU-003");
});

test("unknown requested SKU falls back safely to default in-stock variant or fallbackSku", () => {
  assert.equal(resolveInitialVariantSku(variants, "FALLBACK", "UNKNOWN-999"), "SKU-002");
  assert.equal(resolveInitialVariantSku([], "FALLBACK", "SKU-001"), "FALLBACK");
});

test("buildVariantUrl sets sku param only for multi-variant products and preserves other params", () => {
  assert.equal(buildVariantUrl("/urun/yoga-mati", "", "SKU-002", 2), "/urun/yoga-mati?sku=SKU-002");
  assert.equal(buildVariantUrl("/urun/yoga-mati", "?ref=kampanya&sku=SKU-001", "SKU-003", 2), "/urun/yoga-mati?ref=kampanya&sku=SKU-003");
  assert.equal(buildVariantUrl("/urun/defter", "?sku=SKU-001", "SKU-001", 1), "/urun/defter");
});
