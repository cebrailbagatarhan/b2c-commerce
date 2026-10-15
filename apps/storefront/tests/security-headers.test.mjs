import { test } from "node:test";
import assert from "node:assert/strict";
import config from "../next.config.ts";

test("every route gets the baseline security headers", async () => {
  const rules = await config.headers();
  const all = rules.find((rule) => rule.source === "/:path*");
  assert.ok(all, "catch-all header rule exists");
  const headers = Object.fromEntries(all.headers.map((h) => [h.key.toLowerCase(), h.value]));
  assert.equal(headers["x-content-type-options"], "nosniff");
  assert.equal(headers["x-frame-options"], "SAMEORIGIN");
  assert.equal(headers["referrer-policy"], "strict-origin-when-cross-origin");
});
