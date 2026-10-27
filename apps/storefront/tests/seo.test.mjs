import { test } from "node:test";
import assert from "node:assert/strict";
import {
  absoluteUrl,
  breadcrumbJsonLd,
  canonicalUrl,
  encodeSlug,
  slugCanonicalUrl,
  indexingEnabled,
  jsonLdString,
  productJsonLd,
  robotsMeta,
  robotsRules,
  sitemapEntries,
  websiteJsonLd,
} from "../lib/seo.ts";

const on = { STOREFRONT_INDEXING: "enabled", STOREFRONT_SITE_URL: "https://www.example.test/" };

test("indexing is disabled by default and only the exact enabled value turns it on", () => {
  assert.equal(indexingEnabled({}), false);
  assert.equal(indexingEnabled({ STOREFRONT_INDEXING: "true" }), false);
  assert.equal(indexingEnabled({ STOREFRONT_INDEXING: "Enabled " }), true);
  assert.deepEqual(robotsMeta({}), { index: false, follow: false });
  assert.equal(robotsMeta(on).index, true);
});

test("canonical URLs are absolute, strip query/hash and need a valid site URL", () => {
  assert.equal(canonicalUrl("/kategori/defter?brand=x&page=2#a", on), "https://www.example.test/kategori/defter");
  assert.equal(canonicalUrl("/", on), "https://www.example.test");
  assert.equal(canonicalUrl("/kategori/defter", {}), null);
  assert.equal(canonicalUrl("/x", { STOREFRONT_SITE_URL: "javascript:alert(1)" }), null);
  assert.equal(absoluteUrl("/api/v1/catalog/media/1", on), "https://www.example.test/api/v1/catalog/media/1");
  assert.equal(absoluteUrl("https://cdn.example.test/a.jpg", {}), "https://cdn.example.test/a.jpg");
});

test("robots disallow everything when disabled, private paths when enabled", () => {
  assert.deepEqual(robotsRules({}).rules[0].disallow, ["/"]);
  const enabled = robotsRules(on);
  for (const path of ["/hesabim", "/hesap", "/sepet", "/odeme", "/siparis-takip", "/api", "/ui-kit", "/karsilastir", "/arama"]) {
    assert.ok(enabled.rules[0].disallow.includes(path), path);
  }
  assert.equal(enabled.sitemap, "https://www.example.test/sitemap.xml");
});

test("JSON-LD serialization cannot break out of the script element", () => {
  const out = jsonLdString({ name: "</script><script>alert(1)</script> &  " });
  assert.ok(!out.includes("<"));
  assert.ok(!out.includes(">"));
  assert.equal(JSON.parse(out).name, "</script><script>alert(1)</script> &  ");
});

test("product JSON-LD uses real price/stock and never invents ratings", () => {
  const ld = productJsonLd(
    {
      slug: "defter",
      name: "Defter",
      brand: "Marka",
      imageUrls: ["https://x.test/a.jpg"],
      variants: [
        { skuCode: "S1", barcode: "8690000000001", priceMinor: 14990, stockQuantity: 3 },
        { skuCode: "S2", barcode: "abc", priceMinor: 19990, stockQuantity: 0 },
      ],
    },
    on,
  );
  assert.equal(ld["@type"], "Product");
  assert.equal(ld.gtin, "8690000000001");
  assert.equal(ld.offers[0].price, "149.90");
  assert.equal(ld.offers[0].priceCurrency, "TRY");
  assert.equal(ld.offers[0].availability, "https://schema.org/InStock");
  assert.equal(ld.offers[1].availability, "https://schema.org/OutOfStock");
  assert.equal(ld.url, "https://www.example.test/urun/defter");
  const text = JSON.stringify(ld).toLowerCase();
  assert.ok(!text.includes("aggregaterating") && !text.includes("review") && !text.includes("fiyat1"));
  assert.equal(productJsonLd({ slug: "a", name: "A", imageUrls: [], variants: [{ skuCode: "x", barcode: "bad", priceMinor: 100 }] }, on).gtin, undefined);
});

test("product JSON-LD emits aggregateRating only for real counted reviews", () => {
  const product = { slug: "defter", name: "Defter", imageUrls: [], variants: [{ skuCode: "S1", priceMinor: 100, stockQuantity: 1 }] };
  for (const rating of [null, undefined, { average: 4.5, count: 0 }, { average: Number.NaN, count: 3 }, { average: 0, count: 2 }, { average: 6, count: 2 }]) {
    assert.equal(productJsonLd(product, on, rating).aggregateRating, undefined, JSON.stringify(rating));
  }
  const ld = productJsonLd(product, on, { average: 4.3, count: 12 });
  assert.deepEqual(ld.aggregateRating, {
    "@type": "AggregateRating", ratingValue: "4.3", reviewCount: 12, bestRating: "5", worstRating: "1",
  });
});

test("breadcrumb and website JSON-LD", () => {
  const crumbs = breadcrumbJsonLd([{ name: "Ana sayfa", path: "/" }, { name: "Defter", path: "/kategori/defter" }], on);
  assert.equal(crumbs.itemListElement[1].position, 2);
  assert.equal(crumbs.itemListElement[1].item, "https://www.example.test/kategori/defter");
  assert.equal(websiteJsonLd(on).potentialAction.target.urlTemplate, "https://www.example.test/arama?q={search_term_string}");
});

test("sitemap lists static, category, product and campaign URLs", () => {
  const entries = sitemapEntries(
    {
      categories: [{ slug: "defter", updatedAt: "2026-01-01T00:00:00Z" }],
      products: [{ slug: "a b", updatedAt: "2026-02-01T00:00:00Z" }],
      campaigns: [{ slug: "haftalik" }],
    },
    on,
  );
  const urls = entries.map((e) => e.url);
  assert.ok(urls.includes("https://www.example.test/yardim"));
  assert.ok(urls.includes("https://www.example.test/kategori/defter"));
  assert.ok(urls.includes("https://www.example.test/urun/a%20b"));
  assert.ok(urls.includes("https://www.example.test/firsatlar/haftalik"));
  assert.ok(entries.find((e) => e.url.endsWith("/urun/a%20b")).lastModified instanceof Date);
  assert.deepEqual(sitemapEntries({ categories: [], products: [], campaigns: [] }, {}), []);
});

test("canonical URLs and sitemap encode slugs identically", () => {
  assert.equal(encodeSlug("a b"), "a%20b");
  assert.equal(encodeSlug("a%20b"), "a%20b");
  assert.equal(slugCanonicalUrl("urun", "çanta", on), "https://www.example.test/urun/%C3%A7anta");
  const sitemapUrl = sitemapEntries({ categories: [], products: [{ slug: "çanta", updatedAt: null }], campaigns: [] }, on).find((e) => e.url.includes("/urun/")).url;
  assert.equal(sitemapUrl, slugCanonicalUrl("urun", "çanta", on));
});
