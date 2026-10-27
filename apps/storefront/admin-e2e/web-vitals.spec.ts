import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// /performans (field web vitals, N20) against isolated mock responses: no backend, no credentials.

const GENERATED = "2026-10-15T10:30:00Z";
const thresholds = [
  { metric: "LCP", unit: "ms", good: 2500, poor: 4000 },
  { metric: "INP", unit: "ms", good: 200, poor: 500 },
  { metric: "CLS", unit: "", good: 0.1, poor: 0.25 },
  { metric: "TTFB", unit: "ms", good: 800, poor: 1800 },
  { metric: "FCP", unit: "ms", good: 1800, poor: 3000 },
];
const row = (route: string, metric: string, device: string, samples: number, p75: number, rating: string, extra = {}) => ({
  route, metric, device, samples, p75, rating, good: 0, needsImprovement: 0, poor: 0, lowSample: samples < 30, ...extra,
});
const day = {
  window: "24h", from: "2026-10-14T11:00:00Z", generatedAt: GENERATED, minReliableSamples: 30, thresholds,
  rows: [
    row("/", "LCP", "mobile", 240, 1850, "good"),
    row("/", "LCP", "desktop", 180, 900, "good"),
    row("/urun/[slug]", "LCP", "mobile", 410, 3120, "needs-improvement"),
    row("/urun/[slug]", "INP", "mobile", 380, 640, "poor"),
    row("/urun/[slug]", "CLS", "mobile", 410, 0.083, "good"),
    row("/urun/[slug]", "LCP", "desktop", 12, 5200, "poor"),
  ],
};
const week = { ...day, window: "7d", rows: day.rows.slice(0, 2) };

async function mockAdmin(page: Page, roles = ["MANAGEMENT"]) {
  const requests: string[] = [];
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles } });
    if (path === "work-queue") return route.fulfill({ json: { computedAt: GENERATED, groups: [] } });
    if (path === "analytics/web-vitals") {
      requests.push(url.searchParams.get("window") ?? "");
      return route.fulfill({ json: url.searchParams.get("window") === "7d" ? week : day });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return requests;
}

for (const width of [320, 390, 1440]) {
  test(`performance page shows p75 per route with ratings and no overflow at ${width}px`, async ({ page }) => {
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    const requests = await mockAdmin(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/performans");

    await expect(page.getByRole("heading", { name: "Saha performansı (web vitals)", level: 1 })).toBeVisible();
    const product = page.getByRole("article").filter({ has: page.getByRole("heading", { name: "/urun/[slug]" }) });
    await expect(product.getByText("3,12 sn")).toBeVisible();
    await expect(product.getByText("Orta", { exact: true })).toBeVisible();
    await expect(product.getByText("640 ms")).toBeVisible();
    await expect(product.getByText("Zayıf").first()).toBeVisible();
    await expect(product.getByText("0,083")).toBeVisible();
    // Too few samples are labelled instead of presented as fact.
    await expect(product.getByText("12 örnek · az örnek, güvenilmez")).toBeVisible();
    // Rating is conveyed by text, not colour alone; thresholds are listed.
    await expect(page.getByRole("heading", { name: "Eşikler (Google)" })).toBeVisible();
    await expect(page.getByRole("cell", { name: "≤ 2,5 sn" })).toBeVisible();
    // The worst route is listed first.
    const headings = await page.locator(".vitals-card h2").allTextContents();
    expect(headings).toEqual(["/urun/[slug]", "/"]);

    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    expect(requests).toEqual(["24h"]);
    expect(errors).toEqual([]);
    await page.screenshot({ path: `test-results/admin-performance-${width}.png`, fullPage: true });
  });
}

test("switching to 7 days requests the 7d window", async ({ page }) => {
  const requests = await mockAdmin(page, ["ADMIN"]);
  await page.goto("/performans");
  await expect(page.getByRole("heading", { name: "/urun/[slug]" })).toBeVisible();
  await page.getByLabel("Dönem").selectOption("7d");
  await expect(page.getByRole("heading", { name: "/urun/[slug]" })).toHaveCount(0);
  await expect(page.getByText(/Son 7 gün ·/)).toBeVisible();
  expect(requests).toEqual(["24h", "7d"]);
});

test("an empty window explains how data accumulates", async ({ page }) => {
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const path = new URL(route.request().url()).pathname.slice("/api/admin/".length);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles: ["ADMIN"] } });
    if (path === "work-queue") return route.fulfill({ json: { computedAt: GENERATED, groups: [] } });
    return route.fulfill({ json: { ...day, rows: [] } });
  });
  await page.goto("/performans");
  await expect(page.getByText("Bu dönemde henüz örnek yok.")).toBeVisible();
});

test("support staff cannot open the performance page", async ({ page }) => {
  await mockAdmin(page, ["SUPPORT"]);
  await page.goto("/performans");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
});

for (const width of [1440, 390]) {
  test(`performance page has no serious accessibility violations at ${width}px`, async ({ page }) => {
    await mockAdmin(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/performans");
    await expect(page.getByRole("heading", { name: "Saha performansı (web vitals)", level: 1 })).toBeVisible();
    await expect(page.getByText(/yükleniyor/i)).toHaveCount(0);
    const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    const blocking = results.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
    expect(blocking.map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`)).toEqual([]);
  });
}
