import { expect, test, type Page, type Route } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Isolated UI responses for the carrier shipment flow; no real carrier, credentials or addresses.
type Mock = { roles: string[]; requests: { method: string; path: string; body: unknown }[] };

async function boot(page: Page, roles: string[], handler: (path: string, method: string, body: any, route: Route) => Promise<boolean> | boolean): Promise<Mock> {
  const state: Mock = { roles, requests: [] };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length) + url.search;
    const method = route.request().method();
    if (path === "auth/me") return route.fulfill({ json: { id: 7, email: "depo@example.test", roles: state.roles } });
    const body = method === "GET" ? undefined : route.request().postDataJSON();
    state.requests.push({ method, path, body });
    if (await handler(path, method, body, route)) return;
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

const packedTask = {
  orderKey: "ORD-1", orderStatus: "PAID", orderFulfilmentStatus: "UNFULFILLED", eligible: true, shipmentHref: "/siparisler/ORD-1",
  task: { status: "PAKETLENDI", assigneeStaffId: 7, assigneeEmail: "depo@example.test", version: 3, claimedAt: null, pickedAt: null, packedAt: "2026-10-02T08:00:00Z" },
  lines: [{ lineNo: 1, skuCode: "SKU-A", productName: "Kalem", barcode: null, quantity: 1, picked: 1 }], scans: [],
};

const item = (over: Record<string, unknown> = {}) => ({
  packageKey: "pkg-1", status: "CREATED", trackingStatus: null, trackingStatusAt: null, parcelCount: 1, desi: 2, weightKg: null,
  trackingNumber: "DEMO123456789012", publicTrackingUrl: null, labelAvailable: true, labelFormat: "PDF", attempts: 1, outcomeUnknown: false,
  lastError: null, canCancel: true, canRetry: false, createdAt: "2026-10-02T08:05:00Z", updatedAt: "2026-10-02T08:05:00Z", events: [], ...over,
});
const view = (over: Record<string, unknown> = {}) => ({
  orderKey: "ORD-1", gateway: { enabled: true, provider: "fake", displayName: "DEMO Kargo (örnek)" }, packed: true, canRequest: false, items: [], ...over,
});

test("depo: Kargoya ver creates one record, shows status, label link and cancel", async ({ page }) => {
  let current = view({ canRequest: true });
  let polls = 0;
  const state = await boot(page, ["WAREHOUSE"], async (path, method, _body, route) => {
    if (path === "fulfilment/orders/ORD-1") { await route.fulfill({ json: packedTask }); return true; }
    if (path === "carrier-shipments/orders/ORD-1" && method === "GET") {
      polls += 1;
      // the first status read after the request still shows the queue; later reads show the created shipment
      if (polls > 1 && (current.items as any[])[0]?.status === "PENDING") current = view({ items: [item()] });
      await route.fulfill({ json: current }); return true;
    }
    if (path === "carrier-shipments/orders/ORD-1/ship") {
      current = view({ items: [item({ status: "PENDING", trackingNumber: null, labelAvailable: false, canCancel: true, attempts: 0 })] });
      await route.fulfill({ json: current }); return true;
    }
    if (path === "carrier-shipments/orders/ORD-1/packages/pkg-1/cancel") {
      current = view({ canRequest: true, items: [item({ status: "CANCELLED", labelAvailable: false, canCancel: false })] });
      await route.fulfill({ json: current }); return true;
    }
    return false;
  });
  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/depo/ORD-1");
  await expect(page.getByRole("heading", { name: "ORD-1", level: 1 })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Kargo sevkiyatı" })).toBeVisible();
  // carrier in charge: the manual shipment entry is hidden
  await expect(page.getByRole("link", { name: "Kargo bilgisini gir" })).toHaveCount(0);
  await expect(page.getByText(/sistem kargo firmasına bağlanmaz/)).toHaveCount(0);

  const button = page.getByRole("button", { name: "Kargoya ver", exact: true });
  await expect(button).toBeDisabled(); // desi or weight required
  await page.getByLabel("Desi", { exact: true }).fill("2,5");
  await button.click();
  await expect.poll(() => [...state.requests].reverse().find((r) => r.path === "carrier-shipments/orders/ORD-1/ship")?.body).toEqual({ parcelCount: 1, desi: 2.5 });
  await expect(page.getByText("Kargo kaydı sırada")).toBeVisible();
  // the page follows the background job until the shipment exists
  await expect(page.getByText("Paket pkg-1 · Kargo kaydı oluşturuldu")).toBeVisible({ timeout: 15_000 });
  await expect(page.getByText(/Takip no: DEMO123456789012/)).toBeVisible();
  const label = page.getByRole("link", { name: /^Etiketi aç \/ yazdır/ });
  await expect(label).toHaveAttribute("href", "/api/admin/carrier-shipments/orders/ORD-1/packages/pkg-1/label");
  await expect(label).toHaveAttribute("target", "_blank");
  // never a constructed tracking page
  await expect(page.getByRole("link", { name: "Kargo firmasının takip sayfası" })).toHaveCount(0);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);

  await page.getByRole("button", { name: "Kargoyu iptal et" }).click();
  await expect(page.getByText("Paket pkg-1 · Kargo kaydı iptal edildi")).toBeVisible();
  await expect(page.getByRole("button", { name: "Kargoya ver", exact: true })).toBeVisible();
  expect(state.requests.filter((r) => r.path.endsWith("/ship")).length).toBe(1);
});

test("depo: carrier disabled or unreadable keeps the manual shipment entry", async ({ page }) => {
  await boot(page, ["WAREHOUSE"], async (path, _method, _body, route) => {
    if (path === "fulfilment/orders/ORD-1") { await route.fulfill({ json: packedTask }); return true; }
    if (path === "carrier-shipments/orders/ORD-1") { await route.fulfill({ json: view({ gateway: { enabled: false, provider: "disabled", displayName: "" }, packed: true }) }); return true; }
    return false;
  });
  await page.goto("/depo/ORD-1");
  await expect(page.getByRole("link", { name: "Kargo bilgisini gir" })).toHaveAttribute("href", "/siparisler/ORD-1");
  await expect(page.getByText(/sistem kargo firmasına bağlanmaz/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Kargoya ver", exact: true })).toHaveCount(0);
});

test("order detail: SUPPORT sees status and tracking events read-only; public link only when the carrier gave one", async ({ page }) => {
  await boot(page, ["SUPPORT"], async (path, _method, _body, route) => {
    if (path === "order-exports/ORD-1") { await route.fulfill({ json: { exists: false, gatewayEnabled: false, gatewayProvider: "disabled" } }); return true; }
    if (path === "orders/ORD-1") {
      await route.fulfill({ json: {
        customerEmail: "customer@example.test",
        detail: { order: { orderKey: "ORD-1", status: "PAID", fulfilmentStatus: "SHIPPED", grandTotal: 100, createdAt: "2026-10-01T10:00:00Z" }, lines: [], events: [], shipments: [], invoice: { message: "Fatura düzenlenmedi." } },
        addresses: { shipping: {}, billing: {} }, assignment: { staffId: null, email: null, version: 0 }, notes: [], payments: [], returns: { requests: [] },
      } });
      return true;
    }
    if (path === "carrier-shipments/orders/ORD-1") {
      await route.fulfill({ json: view({ items: [item({
        trackingStatus: "IN_TRANSIT", canCancel: false, publicTrackingUrl: "https://carrier.example/t/DEMO1",
        events: [
          { status: "PICKED_UP", label: "x", occurredAt: "2026-10-02T09:00:00Z", location: "Ankara", source: "WEBHOOK" },
          { status: "IN_TRANSIT", label: "x", occurredAt: "2026-10-02T12:00:00Z", location: null, source: "DEMO" },
        ],
      })] }) });
      return true;
    }
    return false;
  });
  await page.goto("/siparisler/ORD-1");
  await expect(page.getByRole("heading", { name: "Kargo sevkiyatı" })).toBeVisible();
  await expect(page.getByText("Son durum: Yolda")).toBeVisible();
  const events = page.getByRole("list", { name: "Kargo hareketleri" });
  await expect(events.getByText("Kargo firması teslim aldı · Ankara")).toBeVisible();
  await expect(events.getByText(/demo olay/)).toBeVisible();
  await expect(page.getByRole("link", { name: "Kargo firmasının takip sayfası" })).toHaveAttribute("href", "https://carrier.example/t/DEMO1");
  // read-only for SUPPORT: no label (it carries the address), no actions
  await expect(page.getByRole("link", { name: /^Etiketi aç/ })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Kargoyu iptal et" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Kargoya ver", exact: true })).toHaveCount(0);
  await expect(page.getByText("yalnız okunur")).toBeVisible();
});

test("order detail: a failed record offers retry and the manual fallback", async ({ page }) => {
  let current = view({ items: [item({ status: "DEAD", trackingNumber: null, labelAvailable: false, canCancel: true, canRetry: true, lastError: "Kargo firması gönderiyi reddetti." })] });
  const state = await boot(page, ["ADMIN"], async (path, _method, _body, route) => {
    if (path === "order-exports/ORD-1") { await route.fulfill({ json: { exists: false, gatewayEnabled: false, gatewayProvider: "disabled" } }); return true; }
    if (path === "orders/ORD-1") {
      await route.fulfill({ json: {
        customerEmail: "customer@example.test",
        detail: { order: { orderKey: "ORD-1", status: "PAID", fulfilmentStatus: "UNFULFILLED", grandTotal: 100, createdAt: "2026-10-01T10:00:00Z" }, lines: [], events: [], shipments: [], invoice: { message: "Fatura düzenlenmedi." } },
        addresses: { shipping: {}, billing: {} }, assignment: { staffId: null, email: null, version: 0 }, notes: [], payments: [], returns: { requests: [] },
      } });
      return true;
    }
    if (path === "carrier-shipments/orders/ORD-1") { await route.fulfill({ json: current }); return true; }
    if (path === "carrier-shipments/orders/ORD-1/packages/pkg-1/retry") {
      current = view({ items: [item({ status: "PENDING", trackingNumber: null, labelAvailable: false, canRetry: false })] });
      await route.fulfill({ json: current }); return true;
    }
    return false;
  });
  await page.goto("/siparisler/ORD-1");
  await expect(page.getByText(/Son hata: Kargo firması gönderiyi reddetti\./)).toBeVisible();
  await expect(page.getByRole("link", { name: "sipariş ekranından" })).toBeVisible();
  await page.getByRole("button", { name: "Kargo kaydını yeniden dene" }).click();
  await expect.poll(() => state.requests.some((r) => r.path === "carrier-shipments/orders/ORD-1/packages/pkg-1/retry")).toBe(true);
  await expect(page.getByText("Paket pkg-1 · Kargo kaydı sırada")).toBeVisible();
});
