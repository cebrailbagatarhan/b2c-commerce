import { test } from "node:test";
import assert from "node:assert/strict";
import { sortCartLines } from "../lib/cart-sort.ts";

const items = [
  { productName: "Zarf", skuCode: "z" },
  { productName: "İğne", skuCode: "i1" },
  { productName: "Arşiv", skuCode: "a" },
  { productName: "iğne", skuCode: "i2" },
];

test("original order returns a new array without modifying the cart", () => {
  const copy = sortCartLines(items, "original");
  assert.notEqual(copy, items);
  assert.deepEqual(copy, items);
});

test("Turkish alphabetical order is stable for equal names", () => {
  assert.deepEqual(sortCartLines(items, "name-asc").map(x => x.skuCode), ["a", "i1", "i2", "z"]);
  assert.deepEqual(sortCartLines(items, "name-desc").map(x => x.skuCode), ["z", "i1", "i2", "a"]);
  assert.deepEqual(items.map(x => x.skuCode), ["z", "i1", "a", "i2"]);
});

test("empty and unknown mode keep the input order", () => {
  assert.deepEqual(sortCartLines([], "name-asc"), []);
  assert.deepEqual(sortCartLines(items, "unrecognized").map(x => x.skuCode), items.map(x => x.skuCode));
});
