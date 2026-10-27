import { test } from "node:test";
import assert from "node:assert/strict";
import { safeNext } from "../lib/safe-next.ts";

test("login redirect preserves local checkout paths", () => {
  assert.equal(safeNext("/odeme?step=adres#teslimat"), "/odeme?step=adres#teslimat");
  assert.equal(safeNext(["/hesabim", "//example.test"]), "/hesabim");
});

test("login redirect rejects browser-normalized external destinations", () => {
  for (const value of [undefined, "", "https://example.test", "//example.test", "/\\example.test", "/\n/example.test", "/\t/example.test", "javascript:alert(1)"]) {
    assert.equal(safeNext(value), null, JSON.stringify(value));
  }
});
