import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const meta = { from: "2026-09-01", to: "2026-09-30", group: "day", timeZone: "Europe/Istanbul", top: 10 };
const dimension = (name: string) => ({
  meta, dimension: name, gross: 780, groupCount: 3,
  rows: [
    { id: 1, code: "S-2", label: `${name} A`, other: false, quantity: 4, orders: 2, merchandise: 400, discount: 30, net: 308.33, tax: 61.67, gross: 370, sharePercent: 47.44 },
    { id: null, code: null, label: "Diğer (2)", other: true, quantity: 4, orders: null, merchandise: 400, discount: 10, net: 300, tax: 60, gross: 410, sharePercent: 52.56 },
  ],
});

async function mockReports(page: Page, roles = ["MANAGEMENT"]) {
  const state = { requests: [] as string[], reviewed: [] as { id: string; body: unknown }[], anomalies: [
    { id: 11, type: "PRICE_ZERO", severity: "CRITICAL", source: "ERP_SYNC", skuId: 1, productId: 1, skuCode: "SKU-11", productName: "Sıfır fiyatlı ürün", oldValue: 100, newValue: 0, changePercent: -100, detail: {}, createdAt: "2026-10-14T08:00:00Z", reviewedAt: null as string | null, reviewedBy: null, reviewedByName: null, reviewNote: null as string | null },
    { id: 12, type: "STOCK_DROP", severity: "WARNING", source: "ADMIN_EDIT", skuId: 2, productId: 2, skuCode: "SKU-12", productName: "Stoğu düşen ürün", oldValue: 100, newValue: 10, changePercent: -90, detail: {}, createdAt: "2026-10-14T07:00:00Z", reviewedAt: null as string | null, reviewedBy: null, reviewedByName: null, reviewNote: null as string | null },
  ] };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    state.requests.push(`${route.request().method()} ${path}${url.search}`);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles } });
    const review = path.match(/^analytics\/catalog-anomalies\/(\d+)\/review$/);
    if (review) {
      const body = route.request().postDataJSON();
      state.reviewed.push({ id: review[1], body });
      const row = state.anomalies.find((item) => String(item.id) === review[1])!;
      row.reviewedAt = "2026-10-14T09:00:00Z"; row.reviewNote = body?.note ?? null;
      return route.fulfill({ json: row });
    }
    if (path === "analytics/catalog-anomalies") {
      const reviewedFilter = url.searchParams.get("reviewed");
      const items = state.anomalies.filter((item) => reviewedFilter === "ALL" || (reviewedFilter === "REVIEWED") === (item.reviewedAt !== null));
      return route.fulfill({ json: { items, total: items.length, page: 0, size: 25 } });
    }
    if (path === "analytics/catalog-anomalies/summary") return route.fulfill({ json: { unreviewedCritical: 1, unreviewedWarning: 1, unreviewedTotal: 2, oldestUnreviewedCritical: "2026-10-14T08:00:00Z" } });
    if (path === "analytics/sales-report/overview") {
      return route.fulfill({ json: {
        meta, totals: { orders: 4, merchandise: 820, discount: 40, shipping: 239.7, net: 849.74, tax: 169.96, gross: 1019.7, averageOrderValue: 254.93, averageNetOrderValue: 212.44, promotionDiscount: 15 },
        series: [
          { periodStart: "2026-09-10", orders: 1, merchandise: 200, discount: 0, shipping: 79.9, net: 233.25, tax: 46.65, gross: 279.9, averageOrderValue: 279.9, newCustomers: 1, returningCustomers: 0 },
          { periodStart: "2026-09-11", orders: 1, merchandise: 400, discount: 40, shipping: 0, net: 300, tax: 60, gross: 360, averageOrderValue: 360, newCustomers: 0, returningCustomers: 1 },
        ],
        customers: { newCustomers: 2, returningCustomers: 1, total: 3 },
        excludedOrders: { AWAITING_PAYMENT: 1, PAYMENT_REVIEW: 1, CANCELLED: 1, EXPIRED: 1 },
      } });
    }
    if (path === "analytics/sales-report/categories") return route.fulfill({ json: dimension("category") });
    if (path === "analytics/sales-report/brands") return route.fulfill({ json: dimension("brand") });
    if (path === "analytics/sales-report/products") return route.fulfill({ json: dimension("product") });
    if (path === "analytics/sales-report/coupons") return route.fulfill({ json: { meta, paidOrders: 4, couponOrders: 1, couponOrderSharePercent: 25, totalDiscount: 40, rows: [{ code: "YAZ10", discountType: "PERCENT", discountValue: 10, orders: 1, discount: 40, merchandise: 400, net: 300, gross: 360, averageDiscount: 40 }] } });
    if (path === "analytics/sales-report/promotions") return route.fulfill({ json: { meta, paidOrders: 4, promotionOrders: 1, promotionOrderSharePercent: 25, totalDiscount: 15, rows: [{ promotionId: 7, name: "Kırtasiyede 3 al 2 öde", type: "BUY_X_PAY_Y", orders: 1, discount: 15, averageDiscount: 15 }] } });
    if (path === "analytics/sales-report/returns") return route.fulfill({ json: { meta, dimension: "product", soldQuantity: 8, returnedQuantity: 2, returnRatePercent: 25, rows: [{ id: 1, code: "S-1", label: "Ürün bir", soldQuantity: 3, returnedQuantity: 1, returnRatePercent: 33.33 }] } });
    if (path === "work-queue") return route.fulfill({ json: { computedAt: "2026-10-14T08:00:00Z", groups: [] } });
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`sales report shows definitions, tables and charts at ${width}px`, async ({ page }) => {
    const state = await mockReports(page);
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/raporlar");
    await expect(page.getByRole("heading", { name: "Satış raporları", level: 1 })).toBeVisible();
    await expect(page.getByText("Brüt ciro", { exact: true })).toBeVisible();
    await expect(page.getByTestId("report-definitions")).toContainText("Yalnız ödenmiş (PAID) siparişler sayılır");
    await expect(page.getByTestId("report-definitions")).toContainText("Ödeme incelemesinde: 1");
    await expect(page.getByRole("img", { name: /Dönem bazında brüt ciro/ })).toBeVisible();
    await expect(page.getByRole("cell", { name: "Diğer (2)" }).first()).toBeVisible();
    await expect(page.getByRole("cell", { name: "YAZ10" })).toBeVisible();
    await expect(page.getByRole("cell", { name: "Kırtasiyede 3 al 2 öde" })).toBeVisible();
    await expect(page.getByText("Kampanya ₺15,00 · Kupon ₺25,00")).toBeVisible();
    await expect(page.getByRole("button", { name: "Excel indir" })).toBeVisible();
    expect(state.requests.filter((r) => r !== "GET auth/me").sort()).toEqual([
      expect.stringContaining("analytics/sales-report/brands?"), expect.stringContaining("analytics/sales-report/categories?"),
      expect.stringContaining("analytics/sales-report/coupons?"), expect.stringContaining("analytics/sales-report/overview?"),
      expect.stringContaining("analytics/sales-report/products?"), expect.stringContaining("analytics/sales-report/promotions?"),
      expect.stringContaining("analytics/sales-report/returns?"),
    ].sort());
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    expect(errors).toEqual([]);
  });
}

test("sales report filters validate the 366 day limit and reload with the chosen grouping", async ({ page }) => {
  const state = await mockReports(page);
  await page.goto("/raporlar");
  await expect(page.getByRole("heading", { name: "Satış raporları", level: 1 })).toBeVisible();
  await page.getByLabel("Başlangıç").fill("2024-01-01");
  await page.getByLabel("Bitiş").fill("2026-01-01");
  await expect(page.locator("p.admin-alert")).toContainText("en fazla 366 gün");
  await expect(page.getByRole("button", { name: "Raporu getir" })).toBeDisabled();
  await page.getByLabel("Başlangıç").fill("2026-09-01");
  await page.getByLabel("Bitiş").fill("2026-09-30");
  await page.getByLabel("Gruplama").selectOption("week");
  state.requests.length = 0;
  await page.getByRole("button", { name: "Raporu getir" }).click();
  await expect.poll(() => state.requests.some((r) => r.includes("overview?from=2026-09-01&to=2026-09-30&group=week"))).toBe(true);
});

for (const role of ["SUPPORT", "WAREHOUSE", "CONTENT"]) {
  test(`${role} cannot open the sales reports`, async ({ page }) => {
    const state = await mockReports(page, [role]);
    await page.goto("/raporlar");
    await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
    expect(state.requests).toEqual(["GET auth/me"]);
  });
}

test("anomaly list can be filtered and reviewed with a note", async ({ page }) => {
  const state = await mockReports(page, ["WAREHOUSE"]);
  await page.goto("/veri-uyarilari");
  await expect(page.getByRole("heading", { name: "Stok ve fiyat uyarıları", level: 1 })).toBeVisible();
  await expect(page.getByRole("cell", { name: /Fiyat sıfır/ })).toBeVisible();
  await expect(page.getByText("Sıfır fiyatlı ürün")).toBeVisible();
  await page.getByLabel("Önem").selectOption("CRITICAL");
  await expect.poll(() => state.requests.some((r) => r.includes("severity=CRITICAL"))).toBe(true);
  await page.getByRole("button", { name: "SKU-11 uyarısını incele" }).click();
  await page.getByLabel("Not (isteğe bağlı)").fill("Netsis fiyatı düzeltildi");
  await page.getByRole("button", { name: "İncelendi olarak işaretle" }).click();
  await expect.poll(() => state.reviewed).toEqual([{ id: "11", body: { note: "Netsis fiyatı düzeltildi" } }]);
  await expect(page.getByText("Sıfır fiyatlı ürün")).toHaveCount(0);
  await page.getByLabel("İnceleme").selectOption("REVIEWED");
  await expect(page.getByText("Not: Netsis fiyatı düzeltildi")).toBeVisible();
});

test("CONTENT sees anomalies read-only, SUPPORT is blocked, dashboard card shows critical count", async ({ page }) => {
  const state = await mockReports(page, ["CONTENT"]);
  await page.goto("/veri-uyarilari");
  await expect(page.getByRole("heading", { name: "Stok ve fiyat uyarıları", level: 1 })).toBeVisible();
  await expect(page.getByRole("button", { name: /uyarısını incele/ })).toHaveCount(0);
  await expect(page.getByText("Bu ekranı yalnız görüntüleyebilirsiniz.")).toBeVisible();
  const support = await page.context().newPage();
  await mockReports(support, ["SUPPORT"]);
  await support.goto("/veri-uyarilari");
  await expect(support.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(state.reviewed).toEqual([]);
});

test("dashboard card links to the anomaly page", async ({ page }) => {
  await mockReports(page, ["MANAGEMENT"]);
  await page.route("**/api/admin/catalog-health", (route) => route.fulfill({ json: { computedAt: "2026-10-14T08:00:00Z", publishedProducts: 0, totalIssues: 0, rules: [] } }));
  await page.route("**/api/admin/system-health", (route) => route.fulfill({ json: { overall: "ok", computedAt: "2026-10-14T08:00:00Z", checks: [], deadItems: [] } }));
  await page.goto("/");
  const card = page.locator("article", { has: page.getByRole("heading", { name: /Stok ve fiyat uyarıları/ }) });
  await expect(card).toContainText("1");
  await expect(card).toContainText("incelenmemiş kritik stok/fiyat uyarısı");
  await card.getByRole("link", { name: /Veri uyarılarını aç/ }).click();
  await expect(page).toHaveURL(/\/veri-uyarilari$/);
});
