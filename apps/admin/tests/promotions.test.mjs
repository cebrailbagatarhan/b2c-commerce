import { test } from "node:test";
import assert from "node:assert/strict";
import {
  MAX_TARGETS, addTarget, draftFrom, emptyDraft, isoToIstanbulLocal, istanbulLocalToIso, matchesQuery, promotionStatus, removeTarget,
  ruleSummary, toInput, withScope,
} from "../lib/promotions.ts";

const money = (value) => `${value.toFixed(2)} TL`;
const rule = (overrides = {}) => ({
  id: 1, name: "Test", type: "PERCENT_OFF", targetScope: "CATEGORY", targetKeys: ["kitap"], percentOff: 15, fixedOff: null,
  thresholdGross: null, buyQuantity: null, payQuantity: null, maxDiscount: null, startsAt: "2026-10-01T00:00:00Z",
  endsAt: "2026-11-01T00:00:00Z", active: true, priority: 100, stackableWithCoupon: false, version: 1,
  createdAt: "2026-10-01T00:00:00Z", updatedAt: "2026-10-01T00:00:00Z", ...overrides,
});

test("datetime-local values are Europe/Istanbul wall clock and round-trip through UTC", () => {
  assert.equal(istanbulLocalToIso("2026-10-15T09:30"), "2026-10-15T09:30:00+03:00");
  assert.equal(isoToIstanbulLocal("2026-10-15T06:30:00Z"), "2026-10-15T09:30");
  assert.equal(isoToIstanbulLocal(istanbulLocalToIso("2026-12-31T23:59")), "2026-12-31T23:59");
  // 21:30 UTC is already the next day in Istanbul
  assert.equal(isoToIstanbulLocal("2026-10-15T21:30:00Z"), "2026-10-16T00:30");
});

test("status follows the active flag and the window", () => {
  const now = Date.parse("2026-10-15T00:00:00Z");
  assert.equal(promotionStatus(rule(), now), "ACTIVE");
  assert.equal(promotionStatus(rule({ active: false }), now), "PASSIVE");
  assert.equal(promotionStatus(rule({ startsAt: "2026-10-20T00:00:00Z" }), now), "SCHEDULED");
  assert.equal(promotionStatus(rule({ endsAt: "2026-10-15T00:00:00Z" }), now), "ENDED");
});

test("rule summaries read naturally for every type", () => {
  assert.match(ruleSummary(rule(), money), /^%15 indirim — kategoriler: kitap$/);
  assert.match(ruleSummary(rule({ type: "BUY_X_PAY_Y", buyQuantity: 3, payQuantity: 2, maxDiscount: 100 }), money), /3 al 2 öde.*en fazla 100.00 TL/);
  assert.match(ruleSummary(rule({ type: "THRESHOLD_FIXED", targetScope: "ALL", targetKeys: [], fixedOff: 25, thresholdGross: 200 }), money), /200.00 TL ve üzeri sepette 25.00 TL indirim — tüm sepet/);
});

test("request body only carries the fields of the chosen type and parses Turkish decimals", () => {
  const draft = { ...draftFrom(rule()), targets: [{ slug: "kitap", name: "Kitap" }, { slug: "kirtasiye", name: "Kırtasiye" }, { slug: "oyuncak", name: "Oyuncak" }, { slug: "kitap", name: "Kitap (yinelenen)" }], percentOff: "12,5", maxDiscount: "40,00" };
  const body = toInput(draft);
  assert.deepEqual(body.targetKeys, ["kitap", "kirtasiye", "oyuncak"]);
  assert.equal(body.percentOff, 12.5);
  assert.equal(body.maxDiscount, 40);
  assert.equal(body.fixedOff, null);
  assert.equal(body.buyQuantity, null);
  assert.equal(body.version, 1);
  const threshold = toInput({ ...emptyDraft(), type: "THRESHOLD_FIXED", targetScope: "ALL", targets: [{ slug: "x", name: "x" }], fixedOff: "25", thresholdGross: "200" });
  assert.deepEqual(threshold.targetKeys, []);
  assert.equal(threshold.percentOff, null);
  assert.equal(threshold.version, null);
});

test("a loaded rule becomes slug chips and goes back to the API as the same slugs", () => {
  const draft = draftFrom(rule({ targetKeys: ["kitap", "defter"] }));
  assert.deepEqual(draft.targets, [{ slug: "kitap", name: "kitap" }, { slug: "defter", name: "defter" }]);
  assert.deepEqual(toInput(draft).targetKeys, ["kitap", "defter"]);
});

test("targets are added once, capped at the server limit and removed by slug", () => {
  let targets = [];
  targets = addTarget(targets, { slug: "a", name: "A" });
  assert.equal(addTarget(targets, { slug: "a", name: "A again" }), targets);
  assert.equal(addTarget(targets, { slug: "b", name: "B" }).length, 2);
  assert.deepEqual(removeTarget(addTarget(targets, { slug: "b", name: "B" }), "a").map((t) => t.slug), ["b"]);
  const full = Array.from({ length: MAX_TARGETS }, (_, i) => ({ slug: `s${i}`, name: `S${i}` }));
  assert.equal(addTarget(full, { slug: "extra", name: "Extra" }), full);
});

test("changing the target kind drops the old slugs; keeping it keeps them", () => {
  const draft = { ...emptyDraft(), targets: [{ slug: "kitap", name: "Kitap" }] };
  assert.equal(withScope(draft, "CATEGORY"), draft);
  assert.deepEqual(withScope(draft, "BRAND").targets, []);
  assert.equal(withScope(draft, "BRAND").targetScope, "BRAND");
});

test("category filter is Turkish aware and ignores accents", () => {
  assert.ok(matchesQuery("Kırtasiye Ürünleri", "kirtasiye"));
  assert.ok(matchesQuery("Işık", "ışık"));
  assert.ok(matchesQuery("IŞIK", "isik"));
  assert.ok(matchesQuery("İstanbul", "istanbul"));
  assert.ok(!matchesQuery("Defter", "kalem"));
  assert.ok(matchesQuery("Defter", "  "));
});
