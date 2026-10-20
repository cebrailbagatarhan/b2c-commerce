import { test } from "node:test";
import assert from "node:assert/strict";
import { DEFAULT_BRAND_NAME, deriveInitials, resolveBrand } from "@29harf/ui/brand";
import { brandMarkSvg } from "@29harf/ui/brand-mark";

// One configurable store brand (packages/ui/src/brand.ts); the real name is not decided yet.

test("without configuration the neutral default brand is used", () => {
  assert.equal(DEFAULT_BRAND_NAME, "Örnek Mağaza");
  assert.deepEqual(resolveBrand({}), { name: "Örnek Mağaza", shortName: "Örnek Mağaza", initials: "ÖM" });
  assert.deepEqual(resolveBrand({ STORE_BRAND_NAME: "  ", NEXT_PUBLIC_STORE_BRAND_NAME: "" }).name, "Örnek Mağaza");
});

test("STORE_BRAND_NAME wins over NEXT_PUBLIC_STORE_BRAND_NAME, which wins over the default", () => {
  assert.equal(resolveBrand({ STORE_BRAND_NAME: "Server Shop", NEXT_PUBLIC_STORE_BRAND_NAME: "Public Shop" }).name, "Server Shop");
  assert.equal(resolveBrand({ NEXT_PUBLIC_STORE_BRAND_NAME: "Public Shop" }).name, "Public Shop");
});

test("short name and initials default from the name and can be overridden", () => {
  assert.deepEqual(resolveBrand({ STORE_BRAND_NAME: "Mavi Kapı Market" }), { name: "Mavi Kapı Market", shortName: "Mavi Kapı Market", initials: "MK" });
  assert.equal(resolveBrand({ STORE_BRAND_NAME: "Mavi Kapı Market", STORE_BRAND_SHORT_NAME: "Mavi Kapı", STORE_BRAND_INITIALS: "mkm" }).shortName, "Mavi Kapı");
  assert.equal(resolveBrand({ STORE_BRAND_NAME: "Mavi Kapı Market", NEXT_PUBLIC_STORE_BRAND_INITIALS: "mkm" }).initials, "MKM");
  assert.equal(deriveInitials("istanbul"), "İS");
  assert.equal(deriveInitials(""), "");
});

test("the generated mark is an accessible SVG that escapes its text", () => {
  const svg = brandMarkSvg("ÖM", 'A "B" <c>');
  assert.match(svg, /^<svg [^>]*role="img"/);
  assert.ok(svg.includes("<title>A &quot;B&quot; &lt;c&gt;</title>"));
  assert.ok(svg.includes(">ÖM</text>"));
  assert.ok(!/29/.test(svg));
});
