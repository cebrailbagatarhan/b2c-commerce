import { test } from "node:test";
import assert from "node:assert/strict";
import {
  RECENTLY_VIEWED_KEY,
  RECENTLY_VIEWED_MAX,
  batchLookupPath,
  clearRecentlyViewed,
  parseSlugs,
  pushSlug,
  railSlugs,
  readRecentlyViewed,
  recordRecentlyViewed,
} from "../lib/recently-viewed.ts";

function memoryStorage(initial = {}) {
  const data = new Map(Object.entries(initial));
  return {
    getItem: (key) => (data.has(key) ? data.get(key) : null),
    setItem: (key, value) => void data.set(key, String(value)),
    removeItem: (key) => void data.delete(key),
  };
}

const throwingStorage = {
  getItem() { throw new Error("blocked"); },
  setItem() { throw new Error("blocked"); },
  removeItem() { throw new Error("blocked"); },
};

test("most recent slug comes first and duplicates move to the front", () => {
  assert.deepEqual(pushSlug(["a", "b", "c"], "c"), ["c", "a", "b"]);
  assert.deepEqual(pushSlug([], "yeni-urun"), ["yeni-urun"]);
});

test("list is capped at 20 entries", () => {
  assert.equal(RECENTLY_VIEWED_MAX, 20);
  let list = [];
  for (let i = 0; i < 20; i += 1) list = pushSlug(list, `urun-${i}`);
  assert.equal(list.length, RECENTLY_VIEWED_MAX);
  assert.equal(list[0], "urun-19");
});

test("invalid slugs are ignored when recording and when parsing storage", () => {
  assert.deepEqual(pushSlug(["a"], "../evil"), ["a"]);
  assert.deepEqual(pushSlug(["a"], "A B"), ["a"]);
  assert.deepEqual(parseSlugs('["ok-1","<script>","ok-1",5,null,"ok-2"]'), ["ok-1", "ok-2"]);
  assert.deepEqual(parseSlugs("not json"), []);
  assert.deepEqual(parseSlugs('{"a":1}'), []);
  assert.deepEqual(parseSlugs(null), []);
});

test("record, read and clear round-trip through storage", () => {
  const storage = memoryStorage();
  recordRecentlyViewed(storage, "bir");
  recordRecentlyViewed(storage, "iki");
  recordRecentlyViewed(storage, "bir");
  assert.deepEqual(readRecentlyViewed(storage), ["bir", "iki"]);
  assert.equal(storage.getItem(RECENTLY_VIEWED_KEY), '["bir","iki"]');
  clearRecentlyViewed(storage);
  assert.deepEqual(readRecentlyViewed(storage), []);
});

test("blocked or missing storage never throws", () => {
  assert.deepEqual(readRecentlyViewed(throwingStorage), []);
  assert.deepEqual(recordRecentlyViewed(throwingStorage, "bir"), ["bir"]);
  assert.doesNotThrow(() => clearRecentlyViewed(throwingStorage));
  assert.deepEqual(readRecentlyViewed(null), []);
  assert.deepEqual(recordRecentlyViewed(undefined, "bir"), ["bir"]);
});

test("rail excludes the product currently on screen", () => {
  assert.deepEqual(railSlugs(["a", "b", "c"], "a"), ["b", "c"]);
  assert.deepEqual(railSlugs(["a", "b"]), ["a", "b"]);
});

test("a stored list longer than the cap is trimmed when read", () => {
  const stored = JSON.stringify(Array.from({ length: 35 }, (_, i) => `urun-${i}`));
  const read = parseSlugs(stored);
  assert.equal(read.length, 20);
  assert.equal(read[0], "urun-0");
  assert.equal(railSlugs(read).length, 20);
});

test("only slugs are persisted: no timestamps, counts or identifiers", () => {
  const storage = memoryStorage();
  recordRecentlyViewed(storage, "bir");
  recordRecentlyViewed(storage, "iki");
  const raw = storage.getItem(RECENTLY_VIEWED_KEY);
  assert.deepEqual(JSON.parse(raw), ["iki", "bir"]);
  assert.ok(JSON.parse(raw).every((entry) => typeof entry === "string"));
});

test("clearing removes the key itself, not just the entries", () => {
  const storage = memoryStorage({ [RECENTLY_VIEWED_KEY]: '["a"]', other: "keep" });
  clearRecentlyViewed(storage);
  assert.equal(storage.getItem(RECENTLY_VIEWED_KEY), null);
  assert.equal(storage.getItem("other"), "keep");
});

test("the lookup request carries only valid, encoded slugs and at most 20 of them", () => {
  assert.equal(batchLookupPath(["a", "b-2"]), "/api/v1/catalog/products?slugs=a,b-2");
  assert.equal(batchLookupPath(["ok", "../evil", "A B", "x?y=1"]), "/api/v1/catalog/products?slugs=ok");
  const many = Array.from({ length: 40 }, (_, i) => `u-${i}`);
  assert.equal(batchLookupPath(many).split("=")[1].split(",").length, 20);
});
