import { test } from "node:test";
import assert from "node:assert/strict";
import { carrierUrl, entriesForPackage, latestSummary } from "../lib/tracking-timeline.ts";

const entry = (packageKey, status, occurredAt, location = null) => ({ packageKey, status, label: status, occurredAt, location });

test("entries are filtered per package and ordered by occurrence time, not arrival", () => {
  const entries = [
    entry("pkg-1", "DELIVERED", "2026-10-03T10:00:00Z"),
    entry("pkg-2", "IN_TRANSIT", "2026-10-02T10:00:00Z"),
    entry("pkg-1", "PICKED_UP", "2026-10-01T10:00:00Z"),
    entry("pkg-1", "IN_TRANSIT", "2026-10-02T10:00:00Z"),
  ];
  assert.deepEqual(entriesForPackage(entries, "pkg-1").map((e) => e.status), ["PICKED_UP", "IN_TRANSIT", "DELIVERED"]);
  assert.deepEqual(entriesForPackage(entries, "pkg-2").map((e) => e.status), ["IN_TRANSIT"]);
  assert.deepEqual(entriesForPackage(undefined, "pkg-1"), []);
});

test("equal times keep arrival order and unparseable dates sort last", () => {
  const entries = [
    entry("p", "B", "not-a-date"),
    entry("p", "A", "2026-10-01T10:00:00Z"),
    entry("p", "C", "2026-10-01T10:00:00Z"),
  ];
  assert.deepEqual(entriesForPackage(entries, "p").map((e) => e.status), ["A", "C", "B"]);
});

test("only an https URL from the carrier is linked; nothing is ever constructed", () => {
  assert.equal(carrierUrl("https://carrier.example/t/1"), "https://carrier.example/t/1");
  assert.equal(carrierUrl("http://carrier.example/t/1"), null);
  assert.equal(carrierUrl("javascript:alert(1)"), null);
  assert.equal(carrierUrl("not a url"), null);
  assert.equal(carrierUrl(null), null);
  assert.equal(carrierUrl(undefined), null);
});

test("latest summary shows the newest label with its place when known", () => {
  assert.equal(latestSummary([]), null);
  assert.equal(latestSummary([entry("p", "IN_TRANSIT", "2026-10-01T10:00:00Z")]), "IN_TRANSIT");
  assert.equal(latestSummary([entry("p", "IN_TRANSIT", "2026-10-01T10:00:00Z", "Ankara")]), "IN_TRANSIT · Ankara");
});
