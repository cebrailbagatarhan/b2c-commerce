import { brand } from "@29harf/ui/brand";
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  DESCRIPTION_MAX, DESCRIPTION_MIN, LOGO_PATH, TITLE_MAX, TITLE_SUFFIX,
  breadcrumbJsonLd, listingCanonicalUrl, listingFilterCount, listingPage, listingRobots,
  metaDescription, metaTitle, nonceFromCsp, organizationJsonLd, productJsonLd, sitemapEntries, websiteJsonLd,
} from "../lib/seo.ts";
import { cartAnnouncement } from "../lib/cart-announcement.ts";

// N20 (8. tur): structured data shapes, listing indexing rule, length checks, cart announcement.

const on = { STOREFRONT_INDEXING: "enabled", STOREFRONT_SITE_URL: "https://www.example.test/" };

test("organization JSON-LD names the company and points at the real logo route", () => {
  const ld = organizationJsonLd(on);
  assert.equal(ld["@type"], "Organization");
  assert.equal(ld.name, brand.name);
  assert.equal(ld.url, "https://www.example.test");
  assert.equal(ld.logo, "https://www.example.test" + LOGO_PATH);
  // Without a configured site URL there is no url and no logo (nothing invented).
  assert.deepEqual(organizationJsonLd({}), { "@context": "https://schema.org", "@type": "Organization", name: brand.name });
});

test("WebSite SearchAction targets the real /arama?q= route and is omitted without a site URL", () => {
  const ld = websiteJsonLd(on);
  assert.equal(ld.potentialAction["@type"], "SearchAction");
  assert.equal(ld.potentialAction["query-input"], "required name=search_term_string");
  assert.equal(websiteJsonLd({}).potentialAction, undefined);
});

test("Product JSON-LD shape: single offer is an object, TRY prices, zero-price variants are skipped", () => {
  const ld = productJsonLd({
    slug: "kulaklik", name: "Kulaklık", imageUrls: [],
    variants: [{ skuCode: "A", priceMinor: 99900, stockQuantity: 0 }, { skuCode: "B", priceMinor: 0, stockQuantity: 5 }],
  }, on);
  assert.equal(ld.offers["@type"], "Offer");
  assert.equal(ld.offers.price, "999.00");
  assert.equal(ld.offers.priceCurrency, "TRY");
  assert.equal(ld.offers.availability, "https://schema.org/OutOfStock");
  assert.equal(ld.offers.url, "https://www.example.test/urun/kulaklik");
  assert.equal(ld.image, undefined);
  assert.equal(ld.aggregateRating, undefined);
});

test("breadcrumb positions are consecutive and items without a site URL are dropped", () => {
  const ld = breadcrumbJsonLd([{ name: "Ana sayfa", path: "/" }, { name: "A", path: "/kategori/a" }, { name: "P", path: "/urun/p" }], on);
  assert.deepEqual(ld.itemListElement.map((e) => e.position), [1, 2, 3]);
  assert.equal(ld.itemListElement[0].item, "https://www.example.test");
  assert.deepEqual(breadcrumbJsonLd([{ name: "x", path: "/" }], {}).itemListElement, []);
});

test("CSP nonce is read from the policy header for JSON-LD script tags", () => {
  assert.equal(nonceFromCsp("default-src 'self'; script-src 'self' 'nonce-AbC123+/=' 'strict-dynamic'"), "AbC123+/=");
  assert.equal(nonceFromCsp("default-src 'self'"), undefined);
  assert.equal(nonceFromCsp(null), undefined);
});

test("listing canonical keeps only the page number; tracking and filters are dropped", () => {
  assert.equal(listingCanonicalUrl("kategori", "defter", 0, on), "https://www.example.test/kategori/defter");
  assert.equal(listingCanonicalUrl("kategori", "defter", 2, on), "https://www.example.test/kategori/defter?page=2");
  assert.equal(listingCanonicalUrl("kategori", "defter", 0, {}), null);
  assert.equal(listingPage("3"), 3);
  assert.equal(listingPage("-4"), 0);
  assert.equal(listingPage(["2", "5"]), 2);
  assert.equal(listingPage("abc"), 0);
});

test("listing robots: one filter indexable, two filters or a sort order noindex", () => {
  assert.equal(listingFilterCount({ utm_source: "x", gclid: "y" }), 0);
  assert.equal(listingFilterCount({ brand: "a" }), 1);
  assert.equal(listingFilterCount({ brand: "a", minPrice: "10" }), 2);
  assert.equal(listingFilterCount({ attribute: ["a:1", "b:2"] }), 2);
  assert.equal(listingFilterCount({ brand: "  " }), 0);
  assert.deepEqual(listingRobots({}, on), { index: true, follow: true });
  assert.deepEqual(listingRobots({ brand: "a", utm_source: "x" }, on), { index: true, follow: true });
  assert.deepEqual(listingRobots({ brand: "a", maxPrice: "50" }, on), { index: false, follow: true });
  assert.deepEqual(listingRobots({ sort: "price-asc" }, on), { index: false, follow: true });
  assert.deepEqual(listingRobots({}, {}), { index: false, follow: true });
});

test("titles and descriptions stay within search-result length limits", () => {
  const longName = "Çok uzun adlı bir ürün: Profesyonel Spiralli Kareli Defter 5'li Set Ekstra Kalın Kapaklı Okul Ofis İçin";
  const title = metaTitle(longName);
  assert.ok((title + TITLE_SUFFIX).length <= TITLE_MAX, title);
  assert.ok(title.endsWith("…"));
  assert.equal(metaTitle("Daily Grid Defter"), "Daily Grid Defter");
  assert.ok(!/\s…$/.test(title));

  const fallback = `Daily Grid Defter ${brand.name} sayfasında. Güncel fiyat, stok durumu ve teslimat bilgisini inceleyin.`;
  for (const source of [undefined, "", "Kısa.", "Kısa açıklama", "x".repeat(400), "kelime ".repeat(80)]) {
    const text = metaDescription(source, fallback);
    assert.ok(text.length >= DESCRIPTION_MIN && text.length <= DESCRIPTION_MAX, `${text.length}: ${text}`);
    assert.ok(!text.includes("  "));
  }
  assert.ok(metaDescription("Kısa.", fallback).startsWith("Kısa. Daily Grid"));
  const normal = "Spiralli, kareli sayfalara sahip defter; ders notları ve günlük planlar için dayanıklı kapak ve kaliteli kağıt.";
  assert.equal(metaDescription(normal, fallback), normal);
});

test("sitemap lists collections and never private areas", () => {
  const urls = sitemapEntries({ categories: [], products: [], campaigns: [{ slug: "yaz-firsatlari" }] }, on).map((e) => e.url);
  assert.ok(urls.includes("https://www.example.test/firsatlar/yaz-firsatlari"));
  assert.ok(urls.includes("https://www.example.test/firsatlar"));
  assert.ok(!urls.some((url) => /\/(sepet|hesabim|hesap|odeme|arama|siparis-takip)/.test(url)));
});

test("cart announcement names count, total, promotions and coupon", () => {
  assert.equal(cartAnnouncement(0, null), "Sepetin boş.");
  assert.equal(cartAnnouncement(2, null), "Sepet güncellendi: 2 ürün.");
  const text = cartAnnouncement(3, { grandTotal: 169.9, couponCode: "YAZ10", promotions: [{ name: "3 al 2 öde", discount: 50 }, { name: "Sıfır", discount: 0 }] });
  assert.match(text, /3 ürün/);
  assert.match(text, /169,90/);
  assert.match(text, /3 al 2 öde/);
  assert.ok(!text.includes("Sıfır"));
  assert.match(text, /kupon YAZ10 uygulandı/);
});
