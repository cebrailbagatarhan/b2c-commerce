import { test } from "node:test";
import assert from "node:assert/strict";
import { saleUnitLabel } from "../lib/sale-unit.ts";

test("plain items and unknown units show nothing", () => {
  assert.equal(saleUnitLabel("ADET", 1), null);
  assert.equal(saleUnitLabel(undefined, undefined), null);
  assert.equal(saleUnitLabel("DUZINE", 12), null);
});

test("package units read as n'li kutu with Turkish vowel harmony", () => {
  assert.equal(saleUnitLabel("KUTU", 12), "12'li kutu");
  assert.equal(saleUnitLabel("KUTU", 6), "6'lı kutu");
  assert.equal(saleUnitLabel("PAKET", 3), "3'lü paket");
  assert.equal(saleUnitLabel("KOLI", 24), "24'lü koli");
  assert.equal(saleUnitLabel("KUTU", 10), "10'lu kutu");
  assert.equal(saleUnitLabel("KUTU", 40), "40'lı kutu");
  assert.equal(saleUnitLabel("PAKET", 100), "100'lü paket");
  assert.equal(saleUnitLabel("PAKET", 9), "9'lu paket");
});

test("a package of one and fractional contents stay readable", () => {
  assert.equal(saleUnitLabel("KUTU", 1), "Kutu");
  assert.equal(saleUnitLabel("KUTU", null), "Kutu");
  assert.equal(saleUnitLabel("KOLI", 1.5), "1,5 adetlik koli");
});

test("measured units are named", () => {
  assert.equal(saleUnitLabel("KG", 1), "Kilogram");
  assert.equal(saleUnitLabel("METRE", 1), "Metre");
});
