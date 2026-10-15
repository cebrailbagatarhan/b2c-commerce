import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Isolated UI responses; no production staff credentials or mutations.
const reportMeta = { from: "2026-09-01", to: "2026-09-30", group: "day", timeZone: "Europe/Istanbul", top: 10 };
const emptyDimension = (dimension: string) => ({ meta: reportMeta, dimension, gross: 0, groupCount: 0, rows: [] });
async function mockAdmin(page: Page, roles = ["ADMIN"], authenticated = true) {
  const state = { roles, authenticated, expired: false, failedOrders: false, retried: false, requests: [] as string[] };
  const member = { accountId: 29, email: "customer@example.test", status: "ACTIVE", emailVerifiedAt: "2026-09-01T10:00:00Z", createdAt: "2026-09-01T10:00:00Z", lastLoginAt: null, failedLogin30d: 0, paidOrders: 1, paidRevenue: 129.90 };
  const order = { orderKey: "TEST-29", accountId: 29, email: member.email, status: "PAID", fulfilmentStatus: "PENDING", currency: "TRY", grandTotal: 129.90, createdAt: "2026-09-01T10:00:00Z", paidAt: "2026-09-01T10:00:00Z" };
  const staff = () => ({ id: 1, email: "staff@example.test", roles: state.roles });
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const path = new URL(route.request().url()).pathname.slice("/api/admin/".length);
    state.requests.push(path);
    if (path === "auth/login") { state.authenticated = true; return route.fulfill({ json: staff() }); }
    if (path === "auth/logout") { state.authenticated = false; return route.fulfill({ status: 204 }); }
    if (!state.authenticated || state.expired) return route.fulfill({ status: 401, json: { error: "Oturum süresi doldu." } });
    if (path === "auth/me") return route.fulfill({ json: staff() });
    if (path === "order-search" && state.failedOrders) return route.fulfill({ status: 503, json: { error: "Siparişler geçici olarak kullanılamıyor." } });
    if (path === "notifications/7/retry") { state.retried = true; return route.fulfill({ json: {} }); }
    const responses: Record<string, unknown> = {
      "work-queue": { computedAt: "2026-10-03T08:00:00Z", groups: [] },
      "catalog-health": { computedAt: "2026-10-03T08:00:00Z", publishedProducts: 1, totalIssues: 0, rules: [] },
      "system-health": { overall: "ok", computedAt: "2026-10-03T08:00:00Z", checks: [], deadItems: [] },
      overview: { membersTotal: 1, membersVerified: 1, activeMembers7d: 1, logins7d: 2, paidOrders7d: 1, revenue7d: 129.90, paidOrders30d: 1, revenue30d: 129.90 },
      members: [member], "members/29": { member, accessEvents: [], orders: [order] }, orders: [order], "order-search": {items:[order],total:1,page:0,size:25},
      notifications: [{ id: 7, templateKey: "ORDER_PAID", recipientEmail: member.email, status: state.retried ? "PENDING" : "RETRY", attempts: 1, sentAt: null, lastError: null }],
      "catalog/products": [], "catalog/products/search": { items: [], total: 0, page: 0, size: 25 }, "catalog/categories": [], "catalog/sync": { configured: false, source: "NETSIS", note: "Test ortamı", recentRuns: [] },
      campaigns: [],
      "order-exports": { items: [], page: 0, size: 50, hasNext: false, counts: { PENDING: 0, IN_PROGRESS: 0, FAILED: 0, DEAD: 0, EXPORTED: 0 }, gatewayEnabled: false },
      "analytics/sales-forecast": { dataQuality: "INSUFFICIENT", method: "TEST", sampleDays: 1, paidOrdersInSample: 1, actualRevenue7d: 129.90, actualRevenueSample: 129.90, forecastRevenue7d: null, forecastRevenue30d: null, forecastOrders7d: null, note: "Test tahmini" },
      "analytics/demand-forecast": [],
      "analytics/catalog-anomalies/summary": { unreviewedCritical: 0, unreviewedWarning: 0, unreviewedTotal: 0, oldestUnreviewedCritical: null },
      "analytics/catalog-anomalies": { items: [], total: 0, page: 0, size: 25 },
      "analytics/sales-report/overview": { meta: reportMeta, totals: { orders: 0, merchandise: 0, discount: 0, shipping: 0, net: 0, tax: 0, gross: 0, averageOrderValue: 0, averageNetOrderValue: 0 }, series: [], customers: { newCustomers: 0, returningCustomers: 0, total: 0 }, excludedOrders: {} },
      "analytics/sales-report/categories": emptyDimension("category"),
      "analytics/sales-report/brands": emptyDimension("brand"),
      "analytics/sales-report/products": emptyDimension("product"),
      "analytics/sales-report/coupons": { meta: reportMeta, paidOrders: 0, couponOrders: 0, couponOrderSharePercent: 0, totalDiscount: 0, rows: [] },
      "analytics/sales-report/promotions": { meta: reportMeta, paidOrders: 0, promotionOrders: 0, promotionOrderSharePercent: 0, totalDiscount: 0, rows: [] },
      "analytics/sales-report/returns": { meta: reportMeta, dimension: "product", soldQuantity: 0, returnedQuantity: 0, returnRatePercent: 0, rows: [] },
    };
    if (!(path in responses)) return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
    return route.fulfill({ json: responses[path] });
  });
  return state;
}

async function openMenu(page: Page) {
  const toggle = page.getByRole("button", { name: /^Menü ·/ });
  if (await toggle.isVisible() && await toggle.getAttribute("aria-expanded") !== "true") await toggle.click();
}

for (const width of [320, 390, 1440]) {
  test(`separate admin pages, details and history at ${width}px`, async ({ page }) => {
    const state = await mockAdmin(page, ["SUPPORT"]);
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/siparisler");
    await expect(page.getByRole("heading", { name: "Son siparişler" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Üyeler ve giriş durumu" })).toHaveCount(0);
    expect(state.requests.filter((path) => path !== "auth/me")).toEqual(["order-search"]);
    await openMenu(page);
    const nav = page.getByRole("navigation", { name: "Yönetim bölümleri" });
    await expect(nav.getByRole("link", { name: "Siparişler" })).toHaveAttribute("aria-current", "page");
    await page.screenshot({ path: `test-results/admin-orders-menu-${width}.png`, fullPage: true });
    await nav.getByRole("link", { name: "Üyeler" }).click();
    await expect(page).toHaveURL(/\/uyeler$/);
    await expect(page.getByRole("heading", { name: "Üyeler ve giriş durumu" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Son siparişler" })).toHaveCount(0);
    await page.getByRole("link", { name: "Detay", exact: true }).click();
    await expect(page).toHaveURL(/\/uyeler\/29$/);
    await expect(page.getByRole("heading", { name: "customer@example.test" })).toBeVisible();
    await expect(page.getByRole("heading", { name: "Giriş geçmişi" })).toBeVisible();
    expect(state.requests.filter((path) => path === "auth/me")).toHaveLength(1);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/admin-member-detail-${width}.png`, fullPage: true });
    await page.reload();
    await expect(page.getByRole("heading", { name: "customer@example.test" })).toBeVisible();
    await page.goBack();
    await expect(page).toHaveURL(/\/uyeler$/);
    await expect(page.getByRole("heading", { name: "Üyeler ve giriş durumu" })).toBeVisible();
    await page.goForward();
    await expect(page).toHaveURL(/\/uyeler\/29$/);
    await expect(page.getByRole("heading", { name: "customer@example.test" })).toBeVisible();
    expect(errors).toEqual([]);
  });
}

test("all sections have their own URL and load only their data", async ({ page }) => {
  const state = await mockAdmin(page);
  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "Üye ve satış görünümü" })).toBeVisible();
  await expect.poll(() => [...state.requests].sort()).toEqual(["analytics/catalog-anomalies/summary", "auth/me", "catalog-health", "overview", "system-health", "work-queue"]);
  const routes = [
    ["Ürünler", "/urunler", "Ürünler", ["catalog/products/search", "catalog/categories", "catalog/sync", "catalog/saved-filters", "catalog/skus/export-jobs"]],
    ["Kampanyalar", "/kampanyalar", "Kampanyalar", ["campaigns", "catalog/categories", "catalog/products"]],
    ["Üyeler", "/uyeler", "Üyeler ve giriş durumu", ["members"]],
    ["Siparişler", "/siparisler", "Son siparişler", ["order-search"]],
    ["ERP aktarımı", "/erp-aktarim", "ERP sipariş aktarımı", ["order-exports"]],
    ["Bildirimler", "/bildirimler", "E-posta teslimat durumu", ["notifications"]],
    ["Satış tahmini", "/satis-tahmini", "Ödenmiş siparişlerden ağırlıklı hareketli ortalama", ["analytics/sales-forecast"]],
    ["Stok / talep", "/stok-talep", "SKU bazında talep ve stok kapsama süresi", ["analytics/demand-forecast"]],
    ["Satış raporları", "/raporlar", "Satış raporları", ["analytics/sales-report/overview", "analytics/sales-report/categories", "analytics/sales-report/brands", "analytics/sales-report/products", "analytics/sales-report/coupons", "analytics/sales-report/promotions", "analytics/sales-report/returns"]],
    ["Veri uyarıları", "/veri-uyarilari", "Stok ve fiyat uyarıları", ["analytics/catalog-anomalies"]],
  ] as const;
  for (const [label, url, heading, endpoints] of routes) {
    state.requests.length = 0;
    await page.getByRole("navigation", { name: "Yönetim bölümleri" }).getByRole("link", { name: label, exact: true }).click();
    await expect(page).toHaveURL(new RegExp(`${url}$`));
    await expect(page.getByRole("heading", { name: heading, level: 1, exact: true })).toBeVisible();
    await expect.poll(() => [...state.requests].sort()).toEqual([...endpoints].sort());
    await expect(page.getByRole("navigation").getByRole("link", { name: label, exact: true })).toHaveAttribute("aria-current", "page");
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(1440);
    await page.screenshot({ path: `test-results/admin-page-${url.slice(1)}.png`, fullPage: true });
  }
});

for (const [role, visible, blocked] of [
  ["SUPPORT", "Üyeler", "/urunler"], ["CONTENT", "Ürünler", "/siparisler"],
  ["WAREHOUSE", "Stok / talep", "/uyeler"], ["MANAGEMENT", "Satış tahmini", null],
] as const) {
  test(`role menu and direct URL boundary for ${role}`, async ({ page }) => {
    const state = await mockAdmin(page, [role]);
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto("/");
    const nav = page.getByRole("navigation", { name: "Yönetim bölümleri" });
    await expect(nav.getByRole("link", { name: visible, exact: true })).toBeVisible();
    if (role === "CONTENT") await expect.poll(() => [...state.requests].sort()).toEqual(["analytics/catalog-anomalies/summary", "auth/me", "catalog-health", "work-queue"]);
    if (role === "WAREHOUSE") await expect.poll(() => [...state.requests].sort()).toEqual(["analytics/catalog-anomalies/summary", "auth/me", "work-queue"]);
    if (blocked) {
      await expect(nav.locator(`a[href="${blocked}"]`)).toHaveCount(0);
      state.requests.length = 0;
      await page.goto(blocked);
      await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
      expect(state.requests).toEqual(["auth/me"]);
    }
  });
}

test("deep link survives login, expired session and logout clears the page", async ({ page }) => {
  const state = await mockAdmin(page, ["SUPPORT"], false);
  await page.goto("/uyeler/29");
  await expect(page.getByRole("heading", { name: "Operasyon merkezi" })).toBeVisible();
  expect(state.requests).toEqual(["auth/me"]);
  await page.getByLabel("Personel e-posta").fill("staff@example.test");
  await page.getByLabel("Parola", { exact: true }).fill("test-only-password");
  await page.getByRole("button", { name: "Personel girişi" }).click();
  await expect(page.getByRole("heading", { name: "customer@example.test" })).toBeVisible();
  await expect(page).toHaveURL(/\/uyeler\/29$/);
  state.expired = true;
  await openMenu(page);
  await page.getByRole("navigation").getByRole("link", { name: "Siparişler", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Operasyon merkezi" })).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" })).toHaveCount(0);
  state.expired = false;
  await page.getByLabel("Personel e-posta").fill("staff@example.test");
  await page.getByLabel("Parola", { exact: true }).fill("test-only-password");
  await page.getByRole("button", { name: "Personel girişi" }).click();
  await expect(page.getByRole("heading", { name: "Son siparişler" })).toBeVisible();
  await page.getByRole("button", { name: "Çıkış", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Operasyon merkezi" })).toBeVisible();
  await expect(page.getByText("TEST-29", { exact: true })).toHaveCount(0);
});

test("page errors can be retried and notification retry remains available", async ({ page }) => {
  const state = await mockAdmin(page, ["SUPPORT"]);
  state.failedOrders = true;
  await page.goto("/siparisler");
  await expect(page.locator(".admin-page-state [role=alert]")).toContainText("Siparişler geçici olarak kullanılamıyor.");
  state.failedOrders = false;
  await page.getByRole("button", { name: "Tekrar dene", exact: true }).click();
  await expect(page.getByRole("heading", { name: "Son siparişler" })).toBeVisible();
  await openMenu(page);
  await page.getByRole("navigation").getByRole("link", { name: "Bildirimler", exact: true }).click();
  await page.getByRole("button", { name: "Yeniden dene", exact: true }).click();
  await expect(page.getByRole("cell", { name: "PENDING", exact: true })).toBeVisible();
  expect(state.retried).toBe(true);
});


test("content forms stay usable on narrow mobile pages", async ({ page }) => {
  await mockAdmin(page, ["CONTENT"]);
  await page.setViewportSize({ width: 320, height: 900 });
  for (const [path, title] of [["/urunler", "Ürünler"], ["/kampanyalar", "Kampanyalar"]]) {
    await page.goto(path);
    await expect(page.getByRole("heading", { name: title, exact: true, level: 1 })).toBeVisible();
    await expect(page.locator("form").first()).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320);
    await page.screenshot({ path: `test-results/admin-mobile-${path.slice(1)}.png`, fullPage: true });
  }
});
