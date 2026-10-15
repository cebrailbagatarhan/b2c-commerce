import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

// /birlikte-alinanlar (N23) against isolated mock responses: no backend, no credentials.

const longName = "Okul alışverişinde en çok tercih edilen çok uzun adlı ve mutlaka satırlara sarılması gereken kırtasiye seti";
const pair = (over: Record<string, unknown> = {}) => ({
  productId: 1, slug: "defter", name: "Spiralli Defter", relatedProductId: 2, relatedSlug: "kalem", relatedName: "Kalem Seti",
  supportOrders: 7, supportAccounts: 6, hidden: false, ...over,
});

async function mockAdmin(page: Page, roles = ["ADMIN"]) {
  const state = {
    overview: {
      shelfEnabled: true, jobEnabled: false, minSupport: 3, windowDays: 365, pairCount: 2, hiddenPairCount: 0,
      lastRun: { id: 1, trigger: "MANUAL", status: "SUCCEEDED", startedAt: "2026-10-15T09:00:00Z", finishedAt: "2026-10-15T09:00:02Z", minSupport: 3, windowDays: 365, ordersConsidered: 40, pairsWritten: 4, errorClass: null },
    } as Record<string, unknown>,
    pairs: [pair(), pair({ productId: 3, slug: "uzun", name: longName, relatedProductId: 4, relatedSlug: "silgi", relatedName: "Silgi", supportOrders: 4, supportAccounts: 4 })],
    calls: [] as string[],
    bodies: [] as unknown[],
  };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.slice("/api/admin/".length);
    const method = request.method();
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles } });
    if (path === "work-queue") return route.fulfill({ json: { computedAt: "2026-10-15T10:00:00Z", groups: [] } });
    if (path === "recommendations" && method === "GET") return route.fulfill({ json: state.overview });
    if (path === "recommendations/pairs" && method === "GET") return route.fulfill({ json: state.pairs });
    if (path === "recommendations/settings" && method === "PUT") {
      state.calls.push("settings"); state.bodies.push(request.postDataJSON());
      state.overview = { ...state.overview, shelfEnabled: request.postDataJSON().shelfEnabled };
      return route.fulfill({ json: state.overview });
    }
    if (path === "recommendations/recompute" && method === "POST") {
      state.calls.push("recompute");
      return route.fulfill({ json: (state.overview.lastRun as object) });
    }
    const hide = path.match(/^recommendations\/pairs\/(\d+)\/(\d+)$/);
    if (hide && method === "PUT") {
      state.calls.push(`hide:${hide[1]}:${hide[2]}`); state.bodies.push(request.postDataJSON());
      state.pairs = state.pairs.map((item) => String(item.productId) === hide[1] ? { ...item, hidden: request.postDataJSON().hidden } : item);
      return route.fulfill({ json: { hidden: request.postDataJSON().hidden } });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`recommendations panel shows status, pairs and wraps long names at ${width}px`, async ({ page }) => {
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await mockAdmin(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/birlikte-alinanlar");
    await expect(page.getByRole("heading", { name: "Birlikte alınanlar", level: 1 })).toBeVisible();
    await expect(page.getByText("Raf durumu: Açık")).toBeVisible();
    await expect(page.getByText(/Elle · Başarılı · 40 sipariş, 4 çift/)).toBeVisible();
    await expect(page.getByText("kapalı (RECOMMENDATIONS_JOB_ENABLED)")).toBeVisible();
    await expect(page.getByText(longName)).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    const outside = await page.evaluate((w) => [...document.querySelectorAll(".rec-panel button, .rec-search button, .rec-table button")]
      .filter((el) => el.getBoundingClientRect().right > w + 1).length, width);
    expect(outside).toBe(0);
    expect(errors).toEqual([]);
    await page.screenshot({ path: `test-results/admin-recommendations-${width}.png`, fullPage: true });
  });
}

test("recompute, shelf switch and pair hiding call the API", async ({ page }) => {
  const state = await mockAdmin(page, ["MANAGEMENT"]);
  await page.goto("/birlikte-alinanlar");
  await page.getByRole("button", { name: "Şimdi hesapla" }).click();
  await expect(page.getByText("Hesaplama tamamlandı.")).toBeVisible();
  await page.getByRole("button", { name: "Rafı tüm mağazada kapat" }).click();
  await expect(page.getByText("Raf tüm ürünlerde kapatıldı.")).toBeVisible();
  await expect(page.getByText("Raf durumu: Kapalı")).toBeVisible();
  await page.getByRole("button", { name: "Spiralli Defter ve Kalem Seti çiftini gizle" }).click();
  await expect(page.getByText("Çift gizlendi.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Spiralli Defter ve Kalem Seti çiftini yeniden göster" })).toBeVisible();
  expect(state.calls).toEqual(["recompute", "settings", "hide:1:2"]);
  expect(state.bodies).toEqual([{ shelfEnabled: false }, { hidden: true }]);
});

test("support staff cannot open the page", async ({ page }) => {
  await mockAdmin(page, ["SUPPORT"]);
  await page.goto("/birlikte-alinanlar");
  await expect(page.getByRole("button", { name: "Şimdi hesapla" })).toHaveCount(0);
});

test("recommendations panel has no accessibility violations", async ({ page }) => {
  await mockAdmin(page);
  await page.goto("/birlikte-alinanlar");
  await expect(page.getByRole("heading", { name: "Birlikte alınanlar", level: 1 })).toBeVisible();
  const results = await new AxeBuilder({ page }).analyze();
  expect(results.violations.filter((violation) => ["serious", "critical"].includes(violation.impact ?? ""))).toEqual([]);
});
