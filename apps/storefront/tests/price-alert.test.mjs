import { test } from "node:test";
import assert from "node:assert/strict";
import { parseTargetPrice, priceAlertSummary, sanitizePriceAlerts } from "../lib/price-alert.ts";

test("empty target means any drop", () => {
  assert.deepEqual(parseTargetPrice("  ", 10000), { ok: true, targetPrice: null });
});

test("accepts comma or dot decimals and converts without float drift", () => {
  assert.deepEqual(parseTargetPrice("80", 10000), { ok: true, targetPrice: 80 });
  assert.deepEqual(parseTargetPrice("79,9", 10000), { ok: true, targetPrice: 79.9 });
  assert.deepEqual(parseTargetPrice("79.05", 10000), { ok: true, targetPrice: 79.05 });
  assert.deepEqual(parseTargetPrice("99,99", 10000), { ok: true, targetPrice: 99.99 });
});

test("rejects malformed, zero, equal-or-higher and unknown-price targets", () => {
  for (const bad of ["abc", "-5", "1.234,50", "80,123", "1e3", "8 0"]) {
    assert.equal(parseTargetPrice(bad, 10000).ok, false, bad);
  }
  assert.equal(parseTargetPrice("0", 10000).ok, false);
  assert.equal(parseTargetPrice("0,00", 10000).ok, false);
  assert.equal(parseTargetPrice("100", 10000).ok, false);
  assert.equal(parseTargetPrice("100,01", 10000).ok, false);
  assert.equal(parseTargetPrice("50", 0).ok, false);
  assert.equal(parseTargetPrice("50", Number.NaN).ok, false);
});

test("summary text depends on whether a target was set", () => {
  const fmt = (value) => `${value} TL`;
  assert.match(priceAlertSummary({ targetPrice: null, priceAtSubscription: 100 }, fmt), /100 TL altına/);
  assert.match(priceAlertSummary({ targetPrice: 80, priceAtSubscription: 100 }, fmt), /80 TL veya altına/);
});

test("sanitizePriceAlerts drops malformed rows and keeps nulls", () => {
  const rows = sanitizePriceAlerts([
    { skuCode: "A", variantKey: "default", productName: "Ürün", productSlug: "urun", currentPrice: 90, priceAtSubscription: 100, targetPrice: null, createdAt: "2026-10-14T10:00:00Z" },
    { skuCode: "B", productName: "Ürün 2", productSlug: "urun-2", currentPrice: null, priceAtSubscription: "50.5", targetPrice: "40" },
    { skuCode: 5, productName: "x", productSlug: "x", priceAtSubscription: 1 },
    { skuCode: "C", productName: "x", productSlug: "x", priceAtSubscription: "NaN" },
    null,
    "text",
  ]);
  assert.equal(rows.length, 2);
  assert.equal(rows[0].targetPrice, null);
  assert.equal(rows[1].currentPrice, null);
  assert.equal(rows[1].priceAtSubscription, 50.5);
  assert.equal(rows[1].targetPrice, 40);
  assert.deepEqual(sanitizePriceAlerts({ not: "an array" }), []);
});
