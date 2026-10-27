import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Fixture storefront, sample rate 1 (playwright.config.ts). The beacon endpoint is mocked at the network
// layer; the BFF route itself is exercised with plain requests.

const VITALS = ["LCP", "INP", "CLS", "TTFB", "FCP"];

async function hidePage(page: Page) {
  await page.evaluate(() => {
    Object.defineProperty(document, "visibilityState", { value: "hidden", configurable: true });
    document.dispatchEvent(new Event("visibilitychange"));
  });
}

async function painted(page: Page) {
  await page.waitForFunction(() => performance.getEntriesByName("first-contentful-paint").length > 0);
  await page.waitForTimeout(300); // let the web-vitals observers register their callbacks
}

async function captureBeacons(page: Page) {
  const bodies: string[] = [];
  await page.route("**/api/telemetry/web-vitals", async (route) => {
    bodies.push(route.request().postData() ?? "");
    await route.fulfill({ status: 204 });
  });
  return bodies;
}

test("a product page reports vitals with the route template only, never the URL", async ({ page }) => {
  const bodies = await captureBeacons(page);
  await page.goto("/urun/daily-grid-defter?utm_source=test&q=gizli");
  await painted(page);
  await hidePage(page);
  await expect.poll(() => bodies.length).toBeGreaterThan(0);

  const batch = JSON.parse(bodies.join("\n").split("\n")[0]);
  expect(Object.keys(batch).sort()).toEqual(["device", "samples"]);
  expect(batch.device).toBe("desktop");
  expect(batch.samples.length).toBeGreaterThan(0);
  for (const sample of batch.samples) {
    expect(Object.keys(sample).sort()).toEqual(["name", "navigationType", "rating", "route", "value"]);
    expect(VITALS).toContain(sample.name);
    expect(["good", "needs-improvement", "poor"]).toContain(sample.rating);
    expect(sample.route).toBe("/urun/[slug]");
    expect(typeof sample.value).toBe("number");
  }
  expect(batch.samples.map((s: { name: string }) => s.name)).toEqual(expect.arrayContaining(["TTFB"]));
  const raw = bodies.join("");
  expect(raw).not.toContain("daily-grid-defter");
  expect(raw).not.toContain("utm_source");
  expect(raw).not.toContain("gizli");
  expect(raw).not.toContain("http");
});

test("a phone-sized viewport is reported as mobile", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  const bodies = await captureBeacons(page);
  await page.goto("/");
  await painted(page);
  await hidePage(page);
  await expect.poll(() => bodies.length).toBeGreaterThan(0);
  const batch = JSON.parse(bodies[0]);
  expect(batch.device).toBe("mobile");
  expect(batch.samples.every((s: { route: string }) => s.route === "/")).toBe(true);
});

test("Do Not Track disables reporting", async ({ page }) => {
  await page.addInitScript(() => Object.defineProperty(navigator, "doNotTrack", { value: "1", configurable: true }));
  const bodies = await captureBeacons(page);
  await page.goto("/");
  await painted(page);
  await hidePage(page);
  await page.waitForTimeout(1500);
  expect(bodies).toHaveLength(0);
});

test("pages outside the route allowlist are not reported", async ({ page }) => {
  const bodies = await captureBeacons(page);
  await page.goto("/ui-kit");
  await painted(page);
  await hidePage(page);
  await page.waitForTimeout(1500);
  expect(bodies).toHaveLength(0);
});

test("the BFF beacon route rejects empty and oversized bodies without needing the API", async ({ request }) => {
  const empty = await request.post("/api/telemetry/web-vitals", { data: Buffer.alloc(0), headers: { "content-type": "application/json" } });
  expect(empty.status()).toBe(400);
  const huge = await request.post("/api/telemetry/web-vitals", { data: "x".repeat(5000), headers: { "content-type": "application/json" } });
  expect(huge.status()).toBe(413);
});
