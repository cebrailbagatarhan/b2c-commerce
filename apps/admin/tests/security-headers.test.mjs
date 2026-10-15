import { test } from "node:test";
import assert from "node:assert/strict";
import config from "../next.config.ts";

test("every staff route is unframeable by other origins and never leaks the referrer", async () => {
  const rules = await config.headers();
  const all = rules.find((rule) => rule.source === "/:path*");
  assert.ok(all, "catch-all header rule exists");
  const headers = Object.fromEntries(all.headers.map((h) => [h.key.toLowerCase(), h.value]));
  assert.equal(headers["x-content-type-options"], "nosniff");
  assert.equal(headers["x-frame-options"], "SAMEORIGIN");
  assert.equal(headers["referrer-policy"], "same-origin");
});
