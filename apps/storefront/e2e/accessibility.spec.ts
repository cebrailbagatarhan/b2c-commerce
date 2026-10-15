import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// N20 accessibility scan of the storefront pages that render without a backend (fixture catalog).
// Fails on serious/critical WCAG 2.x A/AA violations. Pages that need a live API (account, checkout
// result) are scanned separately in the catalog-integration run.

const pages = [
  "/",
  "/kategori/kirtasiye",
  "/urun/daily-grid-defter",
  "/arama?q=defter",
  "/arama?q=olmayan-urun",
  "/sepet",
  "/hesap/giris",
  "/siparis-takip",
  "/yardim",
  "/karsilastir",
];

async function blockingViolations(page: Page) {
  const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  return results.violations
    .filter((v) => v.impact === "serious" || v.impact === "critical")
    .map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`);
}

async function signedOut(page: Page) {
  // No backend in this run: signed-out and empty responses keep the scanned DOM deterministic.
  await page.route("**/api/account/favorites", (route) => route.fulfill({ json: [] }));
  await page.route("**/api/account/**", (route) => route.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
}

for (const width of [1440, 390]) {
  for (const path of pages) {
    test(`storefront ${path} has no serious accessibility violations at ${width}px`, async ({ page }) => {
      await signedOut(page);
      await page.setViewportSize({ width, height: 900 });
      await page.goto(path);
      await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
      expect(await blockingViolations(page)).toEqual([]);
    });
  }
}

test("mobile filter dialog has no serious accessibility violations while open", async ({ page }) => {
  await signedOut(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/kategori/kirtasiye");
  await page.getByRole("button", { name: "Filtrele" }).click();
  await expect(page.getByRole("dialog", { name: "Filtreler" })).toBeVisible();
  expect(await blockingViolations(page)).toEqual([]);
});
