import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// UI error and layout cases use isolated mock responses; these are not live login evidence.
for (const width of [320, 390, 1440]) {
  test(`support panel layout and failed logout at ${width}px`, async ({ page }) => {
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.setViewportSize({ width, height: 900 });
    await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
    await page.route("**/api/admin/**", async (route) => {
      const path = new URL(route.request().url()).pathname;
      if (path.endsWith("auth/logout")) return route.fulfill({ status: 503, json: { error: "Çıkış geçici olarak kullanılamıyor." } });
      if (path.endsWith("auth/me")) return route.fulfill({ json: { id: 1, email: "long.support.account.for.mobile.regression@example.test", roles: ["SUPPORT"] } });
      if (path.endsWith("work-queue")) return route.fulfill({ json: { computedAt: "2026-10-03T08:00:00Z", groups: [] } });
      if (path.endsWith("overview")) return route.fulfill({ json: { membersTotal: 0, membersVerified: 0, activeMembers7d: 0, logins7d: 0, paidOrders7d: 0, revenue7d: 0, paidOrders30d: 0, revenue30d: 0 } });
      return route.fulfill({ json: [] });
    });
    await page.goto("/");
    await expect(page.getByRole("heading", { name: "Üye ve satış görünümü" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.getByRole("button", { name: "Çıkış", exact: true }).click();
    await expect(page.locator(".admin-alert")).toContainText("Çıkış geçici olarak kullanılamıyor.");
    await expect(page.getByRole("button", { name: "Çıkış", exact: true })).toBeEnabled();
    await expect(page.getByRole("heading", { name: "Üye ve satış görünümü" })).toBeVisible();
    expect(errors).toEqual([]);
    await page.screenshot({ path: `test-results/admin-panel-${width}.png`, fullPage: true });
  });
}
