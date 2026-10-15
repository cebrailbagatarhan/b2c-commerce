import { test } from "node:test";
import assert from "node:assert/strict";
import { upstreamPathSuffix } from "../lib/upstream-path.ts";

test("normal catalog and cart paths are forwarded and encoded", () => {
  assert.equal(upstreamPathSuffix(["v1", "catalog", "products"]), "/v1/catalog/products");
  assert.equal(upstreamPathSuffix(["v1", "catalog", "ürün adı"]), "/v1/catalog/%C3%BCr%C3%BCn%20ad%C4%B1");
  assert.equal(upstreamPathSuffix(undefined), "");
  assert.equal(upstreamPathSuffix([]), "");
});

test("dot segments are refused, including the decoded form of ..%2f", () => {
  assert.equal(upstreamPathSuffix(["..", "actuator", "health"]), null);
  assert.equal(upstreamPathSuffix(["."]), null);
  assert.equal(upstreamPathSuffix(["../..", "actuator", "health"]), null);
  assert.equal(upstreamPathSuffix(["v1", "..%2f"]), "/v1/..%252f");
});

test("separators, empty segments and control characters are refused", () => {
  for (const bad of ["a/b", "a\\b", "", "a\u0000b", "a\nb", "x\u007f"]) {
    assert.equal(upstreamPathSuffix(["v1", bad]), null, JSON.stringify(bad));
  }
});

test("a resolved URL can never leave the intended prefix", () => {
  for (const hostile of [["..", "..", "actuator"], ["v1", "../../actuator"], ["%2e%2e", "x"]]) {
    const suffix = upstreamPathSuffix(hostile);
    if (suffix === null) continue;
    assert.equal(new URL(`http://api.internal/api${suffix}`).pathname.startsWith("/api/"), true);
  }
});
