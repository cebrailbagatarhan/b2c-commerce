import { test } from "node:test";
import assert from "node:assert/strict";
import {
  buildBatch, DEFAULT_SAMPLE_RATE, deviceClass, makeSample, MAX_SAMPLES_PER_BATCH, parseSampleRate, privacyOptOut,
  roundValue, routeTemplate, shouldSample,
} from "../lib/web-vitals-report.ts";

test("pathnames map to route templates and never to real slugs", () => {
  const cases = {
    "/": "/",
    "/urun/daily-grid-defter": "/urun/[slug]",
    "/urun/daily-grid-defter/": "/urun/[slug]",
    "/kategori/kirtasiye": "/kategori/[slug]",
    "/firsatlar": "/firsatlar",
    "/firsatlar/yaz-indirimi": "/firsatlar/[slug]",
    "/hesabim/siparis/ord-123": "/hesabim/siparis/[orderKey]",
    "/arama": "/arama",
    "/odeme/sonuc": "/odeme/sonuc",
  };
  for (const [path, template] of Object.entries(cases)) assert.equal(routeTemplate(path), template, path);
});

test("pages that are not reported yield no route", () => {
  for (const path of ["/odeme/demo", "/hesabim/siparis/ord-1/iade", "/hesap/dogrula", "/ui-kit", "/bilinmeyen", "/urun", "/urun/a/b", "/health"]) {
    assert.equal(routeTemplate(path), null, path);
  }
});

test("sample rate defaults low, tolerates junk and clamps", () => {
  assert.equal(parseSampleRate(undefined), DEFAULT_SAMPLE_RATE);
  assert.equal(parseSampleRate(""), DEFAULT_SAMPLE_RATE);
  assert.equal(parseSampleRate("abc"), DEFAULT_SAMPLE_RATE);
  assert.equal(parseSampleRate("0"), 0);
  assert.equal(parseSampleRate("0.25"), 0.25);
  assert.equal(parseSampleRate("7"), 1);
  assert.equal(parseSampleRate("-3"), 0);
  assert.ok(DEFAULT_SAMPLE_RATE <= 0.1);
});

test("sampling uses the injected random source and never samples at rate 0", () => {
  assert.equal(shouldSample(0, () => 0), false);
  assert.equal(shouldSample(0.05, () => 0.049), true);
  assert.equal(shouldSample(0.05, () => 0.05), false);
  assert.equal(shouldSample(1, () => 0.999), true);
});

test("Do Not Track and Global Privacy Control opt out", () => {
  assert.equal(privacyOptOut({ doNotTrack: "1" }), true);
  assert.equal(privacyOptOut({ globalPrivacyControl: true }), true);
  assert.equal(privacyOptOut({ doNotTrack: "0" }), false);
  assert.equal(privacyOptOut({ doNotTrack: null }), false);
  assert.equal(privacyOptOut(undefined), false);
});

test("device class follows the viewport width only", () => {
  assert.equal(deviceClass(320), "mobile");
  assert.equal(deviceClass(767), "mobile");
  assert.equal(deviceClass(768), "desktop");
  assert.equal(deviceClass(1440), "desktop");
});

test("values are rounded and invalid metrics are dropped before sending", () => {
  assert.equal(roundValue("LCP", 1234.5678), 1234.6);
  assert.equal(roundValue("CLS", 0.123456), 0.1235);
  const ok = makeSample({ name: "LCP", value: 1234.56, rating: "good", navigationType: "navigate" }, "/urun/[slug]");
  assert.deepEqual(ok, { name: "LCP", value: 1234.6, rating: "good", route: "/urun/[slug]", navigationType: "navigate" });
  assert.equal(makeSample({ name: "LCP", value: 1, rating: "good" }, null), null);
  assert.equal(makeSample({ name: "FID", value: 1, rating: "good" }, "/"), null);
  assert.equal(makeSample({ name: "LCP", value: -1, rating: "good" }, "/"), null);
  assert.equal(makeSample({ name: "LCP", value: Number.NaN, rating: "good" }, "/"), null);
  assert.equal(makeSample({ name: "LCP", value: 1, rating: "great" }, "/"), null);
  // An unknown navigation type falls back instead of leaking arbitrary text.
  assert.equal(makeSample({ name: "INP", value: 80, rating: "good", navigationType: "x".repeat(500) }, "/").navigationType, "navigate");
});

test("a batch carries only the whitelisted fields and is capped", () => {
  assert.equal(buildBatch("mobile", []), null);
  const sample = { name: "TTFB", value: 100, rating: "good", route: "/", navigationType: "navigate" };
  const batch = buildBatch("desktop", Array.from({ length: 20 }, () => sample));
  assert.equal(batch.samples.length, MAX_SAMPLES_PER_BATCH);
  assert.deepEqual(Object.keys(batch).sort(), ["device", "samples"]);
  assert.deepEqual(Object.keys(batch.samples[0]).sort(), ["name", "navigationType", "rating", "route", "value"]);
  const json = JSON.stringify(batch);
  assert.ok(!json.includes("http") && !json.includes("?") && !json.includes("slug-value"));
});

test("route templates match the API allowlist (WebVitalsRules.ROUTES) exactly", async () => {
  const { readFile } = await import("node:fs/promises");
  const source = await readFile(new URL("../../../services/commerce-api/src/main/java/com/harf29/commerce/webvitals/WebVitalsRules.java", import.meta.url), "utf8");
  const block = source.match(/Set<String> ROUTES = Set\.of\(([\s\S]*?)\);/)[1];
  const apiRoutes = [...block.matchAll(/"([^"]+)"/g)].map((m) => m[1]).sort();
  const paths = ["/", "/kategori/x", "/urun/x", "/arama", "/firsatlar", "/firsatlar/x", "/karsilastir", "/sepet", "/odeme",
    "/odeme/sonuc", "/hesabim", "/hesabim/siparis/x", "/hesap/giris", "/siparis-takip", "/yardim", "/k"];
  const clientRoutes = paths.map((p) => routeTemplate(p)).sort();
  assert.deepEqual(clientRoutes, apiRoutes);
});
