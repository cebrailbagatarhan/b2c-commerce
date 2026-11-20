import { test } from "node:test";
import assert from "node:assert/strict";
import { buildShareUrl, whatsappShareHref } from "../lib/share.ts";
import { dispatchText, freeShippingProgressText, shippingText } from "../lib/shipping-info.ts";
import { reasonLabel, reorderHeadline } from "../lib/reorder-summary.ts";

test("share URL prefers the canonical and strips query/hash (no tracking params)", () => {
  assert.equal(
    buildShareUrl({ canonical: "https://magaza.example/urun/defter?utm_source=x#a", origin: "https://other", path: "/urun/defter" }),
    "https://magaza.example/urun/defter",
  );
});

test("share URL falls back to origin plus path without query", () => {
  assert.equal(buildShareUrl({ origin: "https://magaza.example/", path: "/urun/defter?x=1" }), "https://magaza.example/urun/defter");
  assert.equal(buildShareUrl({ canonical: "not a url", origin: "http://localhost:3000", path: "/urun/a" }), "http://localhost:3000/urun/a");
  assert.equal(buildShareUrl({ path: "/urun/a" }), "/urun/a");
});

test("WhatsApp link encodes title and URL", () => {
  const href = whatsappShareHref("Defter & Kalem", "https://magaza.example/urun/defter-kalem");
  assert.ok(href.startsWith("https://wa.me/?text="));
  assert.equal(decodeURIComponent(href.split("text=")[1]), "Defter & Kalem https://magaza.example/urun/defter-kalem");
  assert.ok(!href.includes(" "));
});

test("dispatch estimate only appears for a valid configured range", () => {
  assert.equal(dispatchText(null, null), null);
  assert.equal(dispatchText(1, null), null);
  assert.equal(dispatchText(3, 1), null);
  assert.equal(dispatchText(1, 3), "Siparişler tahmini 1–3 iş günü içinde kargoya verilir.");
  assert.equal(dispatchText(2, 2), "Siparişler tahmini 2 iş günü içinde kargoya verilir.");
});

test("shipping text reflects the configured fee and threshold", () => {
  assert.match(shippingText({ shippingGross: 79.9, freeShippingThreshold: 1500 }), /79,90.*1\.500,00.*ücretsiz/);
  assert.equal(shippingText({ shippingGross: 0, freeShippingThreshold: 0 }), "Kargo ücretsizdir.");
  assert.doesNotMatch(shippingText({ shippingGross: 50, freeShippingThreshold: 0 }), /ücretsiz/);
});

test("reorder summary copy", () => {
  assert.equal(reorderHeadline({ added: [], reduced: [], skipped: [{}] }), "Bu siparişteki ürünlerin hiçbiri şu an sepete eklenemedi.");
  assert.equal(reorderHeadline({ added: [{}], reduced: [{}], skipped: [] }), "2 ürün güncel fiyat ve stokla sepetine eklendi.");
  assert.equal(reasonLabel("OUT_OF_STOCK"), "stokta yok");
  assert.equal(reasonLabel(null), "");
});

test("free shipping progress uses merchandise after discounts and configured threshold", () => {
  const rule = { shippingGross: 79.9, freeShippingThreshold: 1500 };
  assert.match(freeShippingProgressText(rule, 1350.25), /149,75.*daha/);
  assert.equal(freeShippingProgressText(rule, 1500), "Sepetin ücretsiz kargo sınırına ulaştı.");
  assert.equal(freeShippingProgressText(rule, 1750), "Sepetin ücretsiz kargo sınırına ulaştı.");
});

test("free shipping progress is hidden without a reliable paid-shipping rule", () => {
  assert.equal(freeShippingProgressText({ shippingGross: 0, freeShippingThreshold: 1500 }, 500), null);
  assert.equal(freeShippingProgressText({ shippingGross: 79.9, freeShippingThreshold: 0 }, 500), null);
  assert.equal(freeShippingProgressText({ shippingGross: 79.9, freeShippingThreshold: 1500 }, NaN), null);
  assert.equal(freeShippingProgressText({ shippingGross: 79.9, freeShippingThreshold: 1500 }, -1), null);
  assert.equal(freeShippingProgressText({ shippingGross: Infinity, freeShippingThreshold: 1500 }, 100), null);
});
