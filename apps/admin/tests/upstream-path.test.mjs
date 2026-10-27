import { test } from "node:test";
import assert from "node:assert/strict";
import { upstreamPathSuffix } from "../lib/upstream-path.ts";

test("admin API paths are forwarded and encoded", () => {
  assert.equal(upstreamPathSuffix(["catalog", "products", "12"]), "/catalog/products/12");
  assert.equal(upstreamPathSuffix(undefined), "");
});

test("dot segments, separators and control characters are refused", () => {
  assert.equal(upstreamPathSuffix(["..", "auth", "me"]), null);
  assert.equal(upstreamPathSuffix(["../auth"]), null);
  assert.equal(upstreamPathSuffix(["."]), null);
  for (const bad of ["a/b", "a\\b", "", "a\u0000b", "a\rb"]) {
    assert.equal(upstreamPathSuffix(["x", bad]), null, JSON.stringify(bad));
  }
});
