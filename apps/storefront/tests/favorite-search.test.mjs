import { test } from "node:test";
import assert from "node:assert/strict";
import { filterFavorites } from "../lib/favorite-search.ts";

const favorites = [
  { slug: "a", name: "Çizgili Defter", brand: "Işık" },
  { slug: "b", name: "Örgü İpi", brand: "Şirin" },
  { slug: "c", name: "Kalem", brand: null },
];

test("blank search preserves original order and does not mutate favorites", () => {
  assert.deepEqual(filterFavorites(favorites, "  "), favorites);
  assert.notStrictEqual(filterFavorites(favorites, ""), favorites);
  assert.deepEqual(favorites.map((item) => item.slug), ["a", "b", "c"]);
});

test("Turkish names match accent-insensitive searches", () => {
  assert.deepEqual(filterFavorites(favorites, "cizgili").map((item) => item.slug), ["a"]);
  assert.deepEqual(filterFavorites(favorites, "orgu ipi").map((item) => item.slug), ["b"]);
});

test("brand is searchable, including dotted/dotless Turkish I", () => {
  assert.deepEqual(filterFavorites(favorites, "isik").map((item) => item.slug), ["a"]);
  assert.deepEqual(filterFavorites(favorites, "sirin").map((item) => item.slug), ["b"]);
});

test("unknown query returns no matches and null brand is safe", () => {
  assert.deepEqual(filterFavorites(favorites, "bulunmuyor"), []);
  assert.deepEqual(filterFavorites(favorites, "kalem").map((item) => item.slug), ["c"]);
});
