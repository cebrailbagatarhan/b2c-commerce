import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Admin list tables on phones (8. tur): below 640px every data table is shown as stacked "card rows"
// (each cell carries its column header as data-label). Mock responses only: no backend, no credentials.

const longName = "Okul alışverişinde kitap ve kırtasiye ürünlerinde geçerli olan çok uzun adlı 3 al 2 öde kampanyası";
const promo = (over: Record<string, unknown> = {}) => ({
  id: 1, name: "Kitapta %15", type: "PERCENT_OFF", targetScope: "CATEGORY", targetKeys: ["kitap"], percentOff: 15, fixedOff: null,
  thresholdGross: null, buyQuantity: null, payQuantity: null, maxDiscount: 100, startsAt: "2026-10-01T00:00:00Z",
  endsAt: "2036-11-01T00:00:00Z", active: true, priority: 10, stackableWithCoupon: true, version: 1,
  createdAt: "2026-10-01T00:00:00Z", updatedAt: "2026-10-01T00:00:00Z", ...over,
});
const campaign = (id: number, name: string) => ({
  id, name, slug: `kampanya-${id}`, status: "ACTIVE", bannerText: "Okul sezonu fırsatları", targetScope: "CATEGORY", targetKey: "kitap",
  startsAt: "2026-10-01T00:00:00Z", endsAt: "2026-12-01T00:00:00Z", couponCode: "OKUL15", discountType: "PERCENT", discountValue: 15,
  maxUses: 100, usedCount: 7, couponActive: true, createdAt: "2026-10-01T00:00:00Z", updatedAt: "2026-10-01T00:00:00Z",
});
const orders = [
  { orderKey: "ord_aaaaaaaaaaaa", email: "uzun.musteri.adresi.test@example.test", status: "PAID", fulfilmentStatus: "UNFULFILLED", grandTotal: 1250.5, createdAt: "2026-10-14T09:00:00Z", assigneeEmail: null, assignmentVersion: 0 },
  { orderKey: "ord_bbbbbbbbbbbb", email: "ikinci@example.test", status: "PAID", fulfilmentStatus: "SHIPPED", grandTotal: 99, createdAt: "2026-10-13T09:00:00Z", assigneeEmail: "depo@example.test", assignmentVersion: 1 },
];

type Screen = { name: string; path: string; ready: string; handler: (path: string) => unknown | undefined };
const screens: Screen[] = [
  {
    name: "otomatik-kampanyalar", path: "/otomatik-kampanyalar", ready: longName,
    handler: (p) => p === "promotions" ? [promo(), promo({ id: 2, name: longName, type: "BUY_X_PAY_Y", targetScope: "PRODUCT", targetKeys: ["defter"], percentOff: null, buyQuantity: 3, payQuantity: 2, maxDiscount: null, stackableWithCoupon: false })]
      : p === "catalog/categories" ? [] : undefined,
  },
  {
    name: "birlikte-alinanlar", path: "/birlikte-alinanlar", ready: "Spiralli Defter",
    handler: (p) => p === "recommendations" ? { shelfEnabled: true, jobEnabled: false, minSupport: 3, windowDays: 365, pairCount: 1, hiddenPairCount: 0, lastRun: null }
      : p === "recommendations/pairs" ? [{ productId: 1, slug: "defter", name: "Spiralli Defter", relatedProductId: 2, relatedSlug: "kalem", relatedName: "Kalem Seti", supportOrders: 7, supportAccounts: 6, hidden: false }] : undefined,
  },
  {
    name: "siparisler", path: "/siparisler", ready: "ord_aaaaaaaaaaaa",
    handler: (p) => p === "order-search" ? { items: orders, total: 2, page: 0, size: 25 } : undefined,
  },
  {
    name: "iadeler", path: "/iadeler", ready: "ret_aaaaaaaaaaaa",
    handler: (p) => p === "returns" ? { items: [{ returnKey: "ret_aaaaaaaaaaaa", orderKey: "ord_aaaaaaaaaaaa", status: "APPROVED", reason: "DAMAGED", createdAt: "2026-10-14T09:00:00Z", version: 1 }], total: 1, page: 0, size: 25 } : undefined,
  },
  {
    name: "faturalar", path: "/faturalar", ready: "ord_ready",
    handler: (p) => p === "invoices" ? { providerConfigured: false, issuanceEnabled: false, message: "Sağlayıcı bağlı değil.", items: [{ orderKey: "ord_ready", grandTotal: 100.5, currency: "TRY", paidAt: "2026-09-28T08:00:00Z", billingType: "BUSINESS", companyName: "Test Şirketi", status: "NOT_PREPARED", preparedAt: null }] }
      : p === "credit-documents" ? { providerConfigured: false, issuanceEnabled: false, autoIssue: false, message: "Sağlayıcı bağlı değil.", items: [
        { kind: "RETURN", orderKey: "ord_ready", reference: "rf_ready", amount: 179.9, currency: "TRY", createdAt: "2026-10-02T10:00:00Z", canIssue: true },
        { kind: "CANCEL", orderKey: "ord_cancelled", reference: "ord_cancelled", amount: 300, currency: "TRY", createdAt: "2026-10-01T10:00:00Z", canIssue: false, blockedReason: "Bu sipariş için iade faturası var; iptal belgesi düzenlenemez." },
      ] } : undefined,
  },
  {
    name: "denetim", path: "/denetim", ready: "STAFF_LOGIN",
    handler: (p) => p === "audit-events" ? { items: [{ id: 1, actorId: 1, actorEmail: "yonetici@example.test", action: "STAFF_LOGIN", targetType: "STAFF", targetKey: "1", createdAt: "2026-10-14T09:00:00Z", metadata: { ip: "masked", reason: "test" } }], total: 1, page: 0, size: 50 } : undefined,
  },
  {
    name: "kampanyalar", path: "/kampanyalar", ready: "Okul sezonu büyük kampanya",
    handler: (p) => p === "campaigns" ? [campaign(1, "Okul sezonu büyük kampanya")] : (p === "catalog/categories" || p === "catalog/products") ? [] : undefined,
  },
];

async function mock(page: Page, screen: Screen) {
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const path = new URL(route.request().url()).pathname.slice("/api/admin/".length);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles: ["ADMIN"] } });
    if (path === "work-queue") return route.fulfill({ json: { computedAt: "2026-10-15T10:00:00Z", groups: [] } });
    const body = screen.handler(path);
    return body === undefined ? route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } }) : route.fulfill({ json: body });
  });
}

for (const screen of screens) {
  for (const width of [320, 390]) {
    test(`${screen.name} table reads as card rows at ${width}px`, async ({ page }) => {
      const errors: string[] = [];
      page.on("pageerror", (error) => errors.push(error.message));
      await mock(page, screen);
      await page.setViewportSize({ width, height: 900 });
      await page.goto(screen.path);
      await expect(page.getByText(screen.ready).first()).toBeVisible();
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);

      // Stacked: every body cell has its header as label and the table is not wider than the viewport.
      const info = await page.evaluate(() => {
        const table = [...document.querySelectorAll<HTMLTableElement>("table[data-stack]")][0];
        const cells = [...table.querySelectorAll<HTMLElement>("tbody tr:first-child > td")];
        const headers = [...table.querySelectorAll("thead th")].map((th) => th.textContent?.trim() ?? "");
        return {
          width: table.getBoundingClientRect().width,
          labels: cells.map((td) => td.dataset.label ?? "(none)"),
          headers,
          tdDisplay: getComputedStyle(cells[0]).display,
          role: table.getAttribute("role"),
          rowRole: table.querySelector("tbody tr")?.getAttribute("role"),
        };
      });
      expect(info.width).toBeLessThanOrEqual(width);
      expect(info.tdDisplay).not.toBe("table-cell");
      expect(info.role).toBe("table");
      expect(info.rowRole).toBe("row");
      info.labels.forEach((label, index) => expect(label, `cell ${index}`).toBe(info.headers[index]));
      await expect(page.locator("table[data-stack] thead").first()).toBeAttached();

      const axe = await new AxeBuilder({ page }).analyze();
      expect(axe.violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(" ")).join(", ")}`)).toEqual([]);
      expect(errors).toEqual([]);
      await page.screenshot({ path: `test-results/tables/${process.env.TABLE_SHOT_PREFIX ?? "after"}-${screen.name}-${width}.png`, fullPage: true });
    });
  }
}

test("tables stay real tables with headers on desktop", async ({ page }) => {
  await mock(page, screens[2]);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto(screens[2].path);
  await expect(page.getByText("ord_aaaaaaaaaaaa")).toBeVisible();
  await expect(page.getByRole("columnheader", { name: "Sipariş", exact: true })).toBeVisible();
  expect(await page.locator("table").first().getAttribute("role")).toBeNull();
  expect(await page.locator("tbody td").first().evaluate((td) => getComputedStyle(td).display)).toBe("table-cell");
});
