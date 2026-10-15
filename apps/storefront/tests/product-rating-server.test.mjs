import { test } from "node:test";
import assert from "node:assert/strict";
import { RATINGS_BATCH_SIZE, createRatingLoader } from "../lib/product-rating-server.ts";

const rating = (slug, count = 3, average = 4.5) => ({ slug, count, average });

test("returns known ratings and marks reviewless products as known-null", async () => {
  const load = createRatingLoader(async () => [rating("a")], () => 30_000);
  assert.deepEqual(await load(["a", "b"]), { a: rating("a"), b: null });
});

test("a failing batch leaves its slugs unknown instead of throwing", async () => {
  const load = createRatingLoader(async () => { throw new Error("down"); }, () => 30_000);
  assert.deepEqual(await load(["a", "b"]), {});
});

test("one failing chunk does not hide the others", async () => {
  const slugs = Array.from({ length: RATINGS_BATCH_SIZE + 2 }, (_, i) => `p${i}`);
  let calls = 0;
  const load = createRatingLoader(async (chunk) => {
    calls += 1;
    if (chunk.includes("p0")) throw new Error("boom");
    return chunk.map((slug) => rating(slug));
  }, () => 0);
  const result = await load(slugs);
  assert.equal(calls, 2);
  assert.equal(Object.keys(result).length, 2);
  assert.ok(result[`p${RATINGS_BATCH_SIZE}`]);
});

test("requests are batched at 48 slugs and duplicates are dropped", async () => {
  const sizes = [];
  const load = createRatingLoader(async (chunk) => { sizes.push(chunk.length); return []; }, () => 0);
  const slugs = Array.from({ length: 100 }, (_, i) => `p${i}`);
  await load([...slugs, ...slugs, ""]);
  assert.deepEqual(sizes.sort((a, b) => b - a), [48, 48, 4]);
});

test("results are cached for the TTL, including known-null, then refetched", async () => {
  let clock = 1_000;
  let calls = 0;
  const load = createRatingLoader(async () => { calls += 1; return [rating("a")]; }, () => 30_000, () => clock);
  await load(["a", "b"]);
  clock += 29_000;
  assert.deepEqual(await load(["a", "b"]), { a: rating("a"), b: null });
  assert.equal(calls, 1);
  clock += 2_000;
  await load(["a"]);
  assert.equal(calls, 2);
});

test("a zero TTL disables caching", async () => {
  let calls = 0;
  const load = createRatingLoader(async () => { calls += 1; return []; }, () => 0);
  await load(["a"]);
  await load(["a"]);
  assert.equal(calls, 2);
});

test("malformed API rows are ignored", async () => {
  const load = createRatingLoader(async () => [null, { slug: "a", count: 0, average: 4 }, { slug: "b", count: 2, average: null }, rating("c")], () => 0);
  assert.deepEqual(await load(["a", "b", "c"]), { a: null, b: null, c: rating("c") });
});
