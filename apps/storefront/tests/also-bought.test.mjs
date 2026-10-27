import { test } from "node:test";
import assert from "node:assert/strict";
import { ALSO_BOUGHT_MIN_SHELF, ALSO_BOUGHT_SHOWN, normalizeAlsoBought, shelfItems } from "../lib/also-bought.ts";

const item = (slug, extra = {}) => ({ slug, name: `Ürün ${slug}`, publicPrice: 10, brand: null, categorySlug: "kitap", imageUrl: null, imageAlt: null, ...extra });

test("non-array payloads produce no shelf", () => {
  assert.deepEqual(normalizeAlsoBought(null), []);
  assert.deepEqual(normalizeAlsoBought({ items: [] }), []);
  assert.deepEqual(shelfItems(normalizeAlsoBought("x")), []);
});

test("keeps API order, drops duplicates, own slug, curated slugs and malformed rows", () => {
  const result = normalizeAlsoBought([
    item("b"), item("a"), item("b"), item("self"), item("curated"), item("Bad_Slug"), item("no-name", { name: " " }),
    item("neg", { publicPrice: -1 }), item("nan", { publicPrice: "x" }), null, 5,
  ], "self", ["curated"]);
  assert.deepEqual(result.map((entry) => entry.slug), ["b", "a"]);
});

test("a missing category falls back and numeric strings become numbers", () => {
  const [entry] = normalizeAlsoBought([{ slug: "a", name: "A", publicPrice: "12.5" }]);
  assert.equal(entry.publicPrice, 12.5);
  assert.equal(entry.categorySlug, "katalog");
  assert.equal(entry.currency, "TRY");
  assert.equal(entry.imageUrl, null);
});

test("never shows more than the page limit", () => {
  const many = Array.from({ length: 30 }, (_, index) => item(`p-${index}`));
  assert.equal(normalizeAlsoBought(many).length, ALSO_BOUGHT_SHOWN);
});

test("too few products means no shelf instead of filler", () => {
  assert.equal(ALSO_BOUGHT_MIN_SHELF, 2);
  assert.deepEqual(shelfItems(normalizeAlsoBought([item("only-one")])), []);
  assert.equal(shelfItems(normalizeAlsoBought([item("a"), item("b")])).length, 2);
});
