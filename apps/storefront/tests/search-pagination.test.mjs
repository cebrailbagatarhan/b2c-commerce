import { test } from "node:test";
import assert from "node:assert/strict";
import { pageHref, paginationTargets } from "../lib/search-pagination.ts";

test("first and last links only appear when they are not adjacent", () => {
  assert.deepEqual(paginationTargets(0, 1), { first: null, previous: null, next: null, last: null });
  assert.deepEqual(paginationTargets(0, 5), { first: null, previous: null, next: 1, last: 4 });
  assert.deepEqual(paginationTargets(1, 5), { first: null, previous: 0, next: 2, last: 4 });
  assert.deepEqual(paginationTargets(2, 5), { first: 0, previous: 1, next: 3, last: 4 });
  assert.deepEqual(paginationTargets(3, 5), { first: 0, previous: 2, next: 4, last: null });
  assert.deepEqual(paginationTargets(4, 5), { first: 0, previous: 3, next: null, last: null });
});

test("search pagination preserves query, filters and encoding without duplicating page", () => {
  const href = pageHref({ q: "şeker & süt", category: "ev", brand: "Örnek", minPrice: "100", page: "9" }, 0);
  assert.equal(href.startsWith("/arama?"), true);
  const params = new URLSearchParams(href.slice(href.indexOf("?") + 1));
  assert.equal(params.get("q"), "şeker & süt");
  assert.equal(params.get("brand"), "Örnek");
  assert.equal(params.get("category"), "ev");
  assert.equal(params.get("minPrice"), "100");
  assert.deepEqual(params.getAll("page"), ["0"]);
});
