import { test } from "node:test";
import assert from "node:assert/strict";
import { COMPLEMENTARY_MAX, normalizeComplementary } from "../lib/complementary.ts";

const item = (slug, extra = {}) => ({ slug, name: `Ürün ${slug}`, publicPrice: 10, brand: null, imageUrl: null, imageAlt: null, ...extra });

test("non-array payloads produce an empty list", () => {
  assert.deepEqual(normalizeComplementary(null), []);
  assert.deepEqual(normalizeComplementary({ items: [] }), []);
  assert.deepEqual(normalizeComplementary("x"), []);
});

test("keeps order, drops duplicates, own slug and malformed rows", () => {
  const result = normalizeComplementary([
    item("b"), item("a"), item("b"), item("self"), item("Bad_Slug"), item("no-name", { name: " " }),
    item("neg", { publicPrice: -1 }), item("nan", { publicPrice: "x" }), null, 5,
  ], "self");
  assert.deepEqual(result.map((entry) => entry.slug), ["b", "a"]);
});

test("caps the rail at the curated maximum", () => {
  const many = Array.from({ length: 30 }, (_, index) => item(`p-${index}`));
  assert.equal(normalizeComplementary(many).length, COMPLEMENTARY_MAX);
});

test("numeric strings from the API become numbers and optional fields default to null", () => {
  const [entry] = normalizeComplementary([{ slug: "a", name: "A", publicPrice: "12.5" }]);
  assert.equal(entry.publicPrice, 12.5);
  assert.equal(entry.brand, null);
  assert.equal(entry.imageUrl, null);
});
