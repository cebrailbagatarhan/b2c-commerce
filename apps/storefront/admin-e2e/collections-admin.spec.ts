import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

for (const width of [320, 1440]) {
  test(`campaign collection scheduling and full catalog lookup at ${width}px`, async ({ page }) => {
    const saved: Record<string, unknown>[] = [];
    let searched = "";
    await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
    await page.route("**/api/admin/**", route => {
      const url = new URL(route.request().url()), key = url.pathname.slice("/api/admin/".length);
      if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "content@example.test", roles: ["CONTENT"] } });
      if (key === "campaigns" && route.request().method() === "POST") { saved.push(route.request().postDataJSON()); return route.fulfill({ json: {} }); }
      if (key === "campaigns") return route.fulfill({ json: [{ id: 1, name: "Planlı seçki", slug: "planli-secki", status: "ACTIVE", bannerText: "Koleksiyon", targetScope: "ALL", targetKey: null, startsAt: "2100-01-01T00:00:00Z", endsAt: "2100-01-08T00:00:00Z", couponCode: null, discountType: null, discountValue: null, maxUses: null, usedCount: 0, couponActive: null }] });
      if (key === "catalog/categories" || key === "catalog/products") return route.fulfill({ json: [] });
      if (key === "catalog/products/search") { searched = url.searchParams.get("q") ?? ""; return route.fulfill({ json: { items: [{ id: 600, slug: "eski-urun", name: "Eski katalog ürünü", skuCode: "00129" }], total: 1, page: 0, size: 25 } }); }
      return route.fulfill({ status: 404 });
    });
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/kampanyalar");
    await expect(page.getByText("Başlangıca 7 gün kala görünür", { exact: true })).toBeVisible();
    await page.getByLabel("Kampanya adı", { exact: true }).fill("Haftanın seçkisi");
    await page.getByLabel("Slug", { exact: true }).fill("haftanin-seckisi");
    await page.locator("#campaign-editor").getByRole("combobox", { name: /^Durum/ }).selectOption("ACTIVE");
    await page.locator("#campaign-editor").getByRole("combobox", { name: /^Hedef/ }).selectOption("PRODUCT");
    await page.getByLabel("Koleksiyon ürünü ara", { exact: true }).fill("00129");
    await page.getByRole("button", { name: "Ürünleri bul" }).click();
    await expect.poll(() => searched).toBe("00129");
    await page.locator("#campaign-editor").getByRole("combobox", { name: /^Hedef ürün/ }).selectOption("eski-urun");
    await page.getByLabel("Başlangıç", { exact: true }).fill("2026-09-29T12:30");
    await page.getByLabel("Bitiş", { exact: true }).fill("2026-10-02T12:30");
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.evaluate(() => window.scrollTo(0, 0));
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0);
    await page.screenshot({ path: `test-results/collection-admin-${width}.png`, fullPage: true });
    await page.getByRole("button", { name: "Kampanyayı oluştur" }).click();
    await expect.poll(() => saved.length).toBe(1);
    expect(saved[0]).toMatchObject({ startsAt: "2026-09-29T09:30:00.000Z", endsAt: "2026-10-02T09:30:00.000Z", status: "ACTIVE", targetScope: "PRODUCT", targetKey: "eski-urun", couponCode: null });
  });
}
