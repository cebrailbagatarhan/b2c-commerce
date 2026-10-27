import { expect, test, type Page, type Route } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Isolated UI responses for the warehouse workflow and bulk operations; no real credentials.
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

const line = (n: number, sku: string, name: string, quantity: number, picked: number, barcode: string | null = null) => ({ lineNo: n, skuCode: sku, productName: name, barcode, quantity, picked });

test("warehouse queue: select orders and open the printable pick list", async ({ page }) => {
  const state = await boot(page, ["WAREHOUSE"], async (path, method, body, route) => {
    if (path.startsWith("fulfilment/queue")) {
      await route.fulfill({ json: { total: 2, page: 0, size: 25, items: [
        { orderKey: "ORD-1", taskStatus: "BEKLIYOR", assigneeStaffId: null, assigneeEmail: null, version: 0, paidAt: "2026-10-01T09:00:00Z", lineCount: 2, unitCount: 3, pickedUnits: 0 },
        { orderKey: "ORD-2", taskStatus: "TOPLANIYOR", assigneeStaffId: 9, assigneeEmail: "ali@example.test", version: 1, paidAt: "2026-10-01T10:00:00Z", lineCount: 1, unitCount: 2, pickedUnits: 1 },
      ] } });
      return true;
    }
    if (path === "fulfilment/pick-lists" && method === "GET") { await route.fulfill({ json: [] }); return true; }
    if (path === "fulfilment/pick-lists" && method === "POST") { await route.fulfill({ json: { listKey: "pl_test", orderCount: 2, skipped: [] } }); return true; }
    if (path === "fulfilment/pick-lists/pl_test") {
      await route.fulfill({ json: { listKey: "pl_test", createdAt: "2026-10-02T08:00:00Z", createdByEmail: "depo@example.test",
        orders: [{ orderKey: "ORD-1", taskStatus: "BEKLIYOR", assigneeEmail: null }, { orderKey: "ORD-2", taskStatus: "TOPLANIYOR", assigneeEmail: "ali@example.test" }],
        dropped: [{ orderKey: "ORD-3", reason: "Sipariş iptal edilmiş." }],
        lines: [{ skuCode: "SKU-A", productName: "Kalem", barcode: "8690000000011", totalQuantity: 4, orders: [{ orderKey: "ORD-1", quantity: 2 }, { orderKey: "ORD-2", quantity: 2 }] }] } });
      return true;
    }
    return false;
  });
  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/depo");
  await expect(page.getByRole("heading", { name: "Depo toplama kuyruğu", level: 1 })).toBeVisible();
  const nav = page.getByRole("button", { name: /^Menü ·/ });
  if (await nav.isVisible()) await nav.click();
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).getByRole("link", { name: "Depo", exact: true })).toBeVisible();
  await expect.poll(() => state.requests.map((r) => r.path.split("?")[0]).sort()).toEqual(["fulfilment/pick-lists", "fulfilment/queue"]);
  const create = page.getByRole("button", { name: /^Seçilenlerden toplama listesi oluştur/ });
  await expect(create).toBeDisabled();
  await page.getByLabel("ORD-1 siparişini listeye ekle").check();
  await page.getByLabel("ORD-2 siparişini listeye ekle").check();
  await expect(create).toContainText("(2)");
  await create.click();
  await expect(page).toHaveURL(/\/depo\/toplama-listesi\/pl_test$/);
  await expect(page.getByRole("heading", { name: /Toplama listesi · 2 sipariş/ })).toBeVisible();
  await expect(page.getByRole("cell", { name: "SKU-A", exact: true })).toBeVisible();
  await expect(page.getByText(/ORD-3 \(Sipariş iptal edilmiş\.\)/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Yazdır", exact: true })).toBeVisible();
  const post = state.requests.find((r) => r.method === "POST");
  expect(post?.body).toEqual({ orderKeys: ["ORD-1", "ORD-2"] });
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  await page.emulateMedia({ media: "print" });
  await expect(page.getByRole("button", { name: "Yazdır", exact: true })).toBeHidden();
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" })).toBeHidden();
});

for (const width of [320, 1440]) {
  test(`pick screen: claim, scan feedback, pack and shipment hand-off at ${width}px`, async ({ page }) => {
    let task: any = {
      orderKey: "ORD-1", orderStatus: "PAID", orderFulfilmentStatus: "UNFULFILLED", eligible: true, shipmentHref: null,
      task: { status: "BEKLIYOR", assigneeStaffId: null, assigneeEmail: null, version: 0, claimedAt: null, pickedAt: null, packedAt: null },
      lines: [line(1, "SKU-A", "Kalem", 2, 0, "8690000000011"), line(2, "SKU-B", "Defter", 1, 0)], scans: [],
    };
    const keys: string[] = [];
    const state = await boot(page, ["WAREHOUSE"], async (path, _method, body, route) => {
      if (path === "fulfilment/orders/ORD-1") { await route.fulfill({ json: task }); return true; }
      if (path === "fulfilment/orders/ORD-1/claim") {
        task = { ...task, task: { ...task.task, status: "TOPLANIYOR", assigneeStaffId: 7, assigneeEmail: "depo@example.test", version: 1 } };
        await route.fulfill({ json: task }); return true;
      }
      if (path === "fulfilment/orders/ORD-1/scan") {
        keys.push(body.requestKey);
        const idx = task.lines.findIndex((l: any) => l.skuCode === body.code || l.barcode === body.code);
        if (idx < 0) { await route.fulfill({ status: 422, json: { error: "Yanlış ürün: okutulan kod bu siparişte yok." } }); return true; }
        const l = task.lines[idx];
        if (l.picked + 1 > l.quantity) { await route.fulfill({ status: 409, json: { error: "Fazla toplama: Kalem için en fazla 0 adet kaldı." } }); return true; }
        task = { ...task, lines: task.lines.map((x: any, i: number) => i === idx ? { ...x, picked: x.picked + 1 } : x),
          scans: [{ id: task.scans.length + 1, lineNo: l.lineNo, skuCode: l.skuCode, quantity: 1, staffEmail: "depo@example.test", createdAt: "2026-10-02T08:00:00Z", voided: false }, ...task.scans] };
        await route.fulfill({ json: { view: task, line: task.lines[idx], replay: false } }); return true;
      }
      if (path === "fulfilment/orders/ORD-1/complete-pick") { task = { ...task, task: { ...task.task, status: "TOPLANDI", version: 2 } }; await route.fulfill({ json: task }); return true; }
      if (path === "fulfilment/orders/ORD-1/pack") { task = { ...task, shipmentHref: "/siparisler/ORD-1", task: { ...task.task, status: "PAKETLENDI", version: 3 } }; await route.fulfill({ json: task }); return true; }
      return false;
    });
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/depo/ORD-1");
    await expect(page.getByRole("heading", { name: "ORD-1", level: 1 })).toBeVisible();
    await expect(page.getByLabel("Barkod veya SKU okut")).toHaveCount(0);
    await page.getByRole("button", { name: "Toplamaya başla" }).click();
    await expect.poll(() => [...state.requests].reverse().find((r) => r.path === "fulfilment/orders/ORD-1/claim")?.body).toEqual({ version: 0 });
    const input = page.getByLabel("Barkod veya SKU okut");
    await expect(input).toBeFocused();
    const box = await input.boundingBox();
    expect(box!.height).toBeGreaterThanOrEqual(48);
    // keyboard-wedge scanner: type the code then Enter
    await input.fill("UNKNOWN");
    await input.press("Enter");
    await expect(page.getByRole("alert").filter({ hasText: "Yanlış ürün" })).toBeVisible();
    await expect(input).toBeFocused();
    await expect(input).toHaveValue("");
    await input.fill("8690000000011");
    await input.press("Enter");
    await expect(page.getByRole("status").filter({ hasText: "Kalem: 1/2" })).toBeVisible();
    await input.fill("SKU-A");
    await input.press("Enter");
    await expect(page.getByRole("status").filter({ hasText: "Kalem: 2/2" })).toBeVisible();
    await input.fill("SKU-A");
    await input.press("Enter");
    await expect(page.getByRole("alert").filter({ hasText: "Fazla toplama" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Toplamayı tamamla" })).toBeDisabled();
    await input.fill("SKU-B");
    await input.press("Enter");
    await expect(page.getByRole("button", { name: "Toplamayı tamamla" })).toBeEnabled();
    expect(new Set(keys).size).toBe(keys.length);
    keys.forEach((key) => expect(key).toMatch(/^[a-f0-9-]{36}$/));
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/warehouse-pick-${width}.png`, fullPage: true });
    await page.getByRole("button", { name: "Toplamayı tamamla" }).click();
    await page.getByRole("button", { name: "Paketlendi olarak işaretle" }).click();
    await expect.poll(() => [...state.requests].reverse().find((r) => r.path === "fulfilment/orders/ORD-1/pack")?.body).toEqual({ version: 2 });
    const link = page.getByRole("link", { name: "Kargo bilgisini gir" });
    await expect(link).toHaveAttribute("href", "/siparisler/ORD-1");
    await expect(page.getByText(/sistem kargo firmasına bağlanmaz/)).toBeVisible();
  });
}

test("orders: bulk assignment with per-item results and CSV export", async ({ page }) => {
  const order = (k: string, v: number) => ({ orderKey: k, email: "customer@example.test", status: "PAID", fulfilmentStatus: "UNFULFILLED", grandTotal: 100, createdAt: "2026-10-01T10:00:00Z", assigneeEmail: null, assignmentVersion: v });
  let exportHit = "";
  const state = await boot(page, ["SUPPORT"], async (path, method, body, route) => {
    if (path.startsWith("order-search/export")) { exportHit = path; await route.fulfill({ status: 200, contentType: "text/csv; charset=utf-8", body: "﻿Sipariş no;Durum\r\nORD-1;PAID\r\n" }); return true; }
    if (path.startsWith("order-search")) { await route.fulfill({ json: { items: [order("ORD-1", 0), order("ORD-2", 3), order("ORD-3", 1)], total: 3, page: 0, size: 25 } }); return true; }
    if (path === "assignable-staff") { await route.fulfill({ json: [{ id: 5, email: "ayse@example.test", displayName: "Ayşe" }] }); return true; }
    if (path === "orders/bulk/assignment") {
      await route.fulfill({ json: { succeeded: 1, failed: 1, results: [{ key: "ORD-1", ok: true, reason: null }, { key: "ORD-2", ok: false, reason: "Sorumlu değişti. Listeyi yenileyin." }] } });
      return true;
    }
    return false;
  });
  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/siparisler");
  await expect(page.getByRole("heading", { name: "Son siparişler" })).toBeVisible();
  await expect.poll(() => state.requests.map((r) => r.path.split("?")[0])).toEqual(["order-search"]);
  await expect(page.getByRole("group", { name: "Toplu sorumlu atama" })).toHaveCount(0);
  await page.getByLabel("ORD-1 siparişini seç").check();
  await page.getByLabel("ORD-2 siparişini seç").check();
  const group = page.getByRole("group", { name: "Toplu sorumlu atama" });
  await expect(group).toContainText("2 sipariş seçildi");
  await expect(group.getByLabel("Sorumlu personel")).toBeEnabled();
  await group.getByLabel("Sorumlu personel").selectOption("5");
  await group.getByRole("button", { name: "Seçilenlere ata" }).click();
  await expect(page.getByRole("status").filter({ hasText: "1 sipariş güncellendi, 1 sipariş güncellenemedi." })).toBeVisible();
  await expect(page.getByText("ORD-2: Sorumlu değişti. Listeyi yenileyin.")).toBeVisible();
  const post = state.requests.find((r) => r.method === "POST");
  expect(post?.body).toEqual({ staffId: 5, items: [{ key: "ORD-1", version: 0 }, { key: "ORD-2", version: 3 }] });
  // failed item stays selected for retry
  await expect(page.getByLabel("ORD-2 siparişini seç")).toBeChecked();
  const [download] = await Promise.all([
    page.waitForEvent("download"),
    page.getByRole("button", { name: "Filtrelenmiş listeyi CSV indir" }).click(),
  ]);
  expect(download.suggestedFilename()).toMatch(/^29harf-siparisler-.*\.csv$/);
  expect(exportHit).toBe("order-search/export");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
});

test("returns: bulk receive only offers approved requests", async ({ page }) => {
  const row = (k: string, status: string, version: number) => ({ returnKey: k, orderKey: "ORD-" + k, status, reason: "DAMAGED", createdAt: "2026-10-01T10:00:00Z", version });
  const state = await boot(page, ["SUPPORT"], async (path, _method, body, route) => {
    if (path.startsWith("returns?")) { await route.fulfill({ json: { items: [row("ret_a", "APPROVED", 1), row("ret_b", "SUBMITTED", 0), row("ret_c", "APPROVED", 2)], total: 3, page: 0, size: 25 } }); return true; }
    if (path === "returns/bulk/receive") {
      await route.fulfill({ json: { succeeded: 1, failed: 1, results: [{ key: "ret_a", ok: true, reason: null }, { key: "ret_c", ok: false, reason: "Talep başka bir işlemle güncellendi. Sayfayı yenileyin." }] } });
      return true;
    }
    return false;
  });
  await page.goto("/iadeler");
  await expect(page.getByRole("heading", { name: "İade talepleri", level: 1 })).toBeVisible();
  await expect(page.getByLabel("ret_b talebini seç")).toHaveCount(0);
  await page.getByLabel("Onaylı iade taleplerini seç").check();
  await expect(page.getByRole("group", { name: "Toplu teslim alma" })).toContainText("2 talep seçildi");
  await page.getByRole("button", { name: "Seçilenleri teslim alındı yap" }).click();
  await expect(page.getByRole("status").filter({ hasText: "1 talep teslim alındı, 1 talep işlenemedi." })).toBeVisible();
  await expect(page.getByText(/ret_c: Talep başka bir işlemle/)).toBeVisible();
  expect(state.requests.find((r) => r.method === "POST")?.body).toEqual({ items: [{ key: "ret_a", version: 1 }, { key: "ret_c", version: 2 }] });
});

test("warehouse pages are limited to WAREHOUSE, ADMIN and MANAGEMENT", async ({ page }) => {
  let reads = 0;
  await boot(page, ["SUPPORT"], async () => { reads++; return false; });
  await page.goto("/depo");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  await page.goto("/depo/toplama-listesi/pl_x");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(reads).toBe(0);
});
