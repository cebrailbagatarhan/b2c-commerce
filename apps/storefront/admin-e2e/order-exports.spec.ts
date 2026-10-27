import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

type Job = {
  id: number; orderKey: string; orderStatus: string; grandTotal: number; currency: string; externalKey: string;
  status: string; attempts: number; nextAttemptAt: string | null; outcomeUnknown: boolean; erpDocumentRef: string | null;
  exportMethod: string | null; manualNote: string | null; lastError: string | null; lastAttemptAt: string | null;
  exportedAt: string | null; createdAt: string;
};

const job = (orderKey: string, status: string, extra: Partial<Job> = {}): Job => ({
  id: orderKey.length, orderKey, orderStatus: "PAID", grandTotal: 129.9, currency: "TRY", externalKey: `b2c:${orderKey}`,
  status, attempts: 0, nextAttemptAt: null, outcomeUnknown: false, erpDocumentRef: null, exportMethod: null,
  manualNote: null, lastError: null, lastAttemptAt: null, exportedAt: null, createdAt: "2026-10-14T08:00:00Z", ...extra,
});

async function mockExports(page: Page, role = "ADMIN") {
  const state = {
    gatewayEnabled: false, retries: 0, manual: null as unknown, requests: [] as string[],
    jobs: [job("ord_dead", "DEAD", { attempts: 10, lastError: "ERP zaman aşımı" }), job("ord_wait", "PENDING", { lastError: "ERP bağlantısı yapılandırılmadı" })],
  };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    state.requests.push(path + url.search);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles: [role] } });
    if (path === "order-exports") {
      const status = url.searchParams.get("status");
      const items = state.jobs.filter((entry) => !status || entry.status === status);
      const counts: Record<string, number> = { PENDING: 0, IN_PROGRESS: 0, FAILED: 0, DEAD: 0, EXPORTED: 0 };
      for (const entry of state.jobs) counts[entry.status] += 1;
      return route.fulfill({ json: { items, page: 0, size: 50, hasNext: false, counts, gatewayEnabled: state.gatewayEnabled } });
    }
    if (path === "order-exports/ord_dead/retry") {
      state.retries += 1;
      const changed = state.jobs[0].status === "DEAD";
      state.jobs[0] = job("ord_dead", "PENDING");
      return route.fulfill({ json: { changed, status: "PENDING" } });
    }
    if (path === "order-exports/ord_wait/manual") {
      state.manual = route.request().postDataJSON();
      state.jobs[1] = job("ord_wait", "EXPORTED", { exportMethod: "MANUAL", erpDocumentRef: "DOC-77", exportedAt: "2026-10-14T09:00:00Z" });
      return route.fulfill({ json: { changed: true, status: "EXPORTED" } });
    }
    if (path === "order-exports/ord_dead") {
      return route.fulfill({ json: { exists: true, job: state.jobs[0], gatewayEnabled: state.gatewayEnabled, gatewayProvider: "disabled" } });
    }
    if (path === "orders/ord_dead") {
      return route.fulfill({ json: {
        customerEmail: "customer@example.test",
        detail: { order: { orderKey: "ord_dead", status: "PAID", fulfilmentStatus: "UNFULFILLED", grandTotal: 129.9, createdAt: "2026-10-14T08:00:00Z" }, lines: [], events: [], shipments: [], invoice: { message: "Fatura düzenlenmedi." } },
        addresses: { shipping: {}, billing: {} }, assignment: { staffId: null, email: null, version: 0 }, notes: [], payments: [], returns: { requests: [] },
      } });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`ERP export page retries and marks manual handling with audit-worthy input at ${width}px`, async ({ page }) => {
    const state = await mockExports(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/erp-aktarim");
    await expect(page.getByRole("heading", { name: "ERP sipariş aktarımı", level: 1 })).toBeVisible();
    await expect(page.getByRole("status").filter({ hasText: "ERP bağlantısı yapılandırılmadı. Aktarım işleri" })).toBeVisible();
    await expect(page.getByRole("cell", { name: "ord_dead", exact: true })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);

    await page.getByLabel("Aktarım durumu").selectOption("DEAD");
    await expect(page.getByRole("cell", { name: "ord_wait", exact: true })).toHaveCount(0);
    await page.getByLabel("Aktarım durumu").selectOption("");

    await page.getByRole("row", { name: /ord_dead/ }).getByRole("button", { name: "Ayrıntı" }).click();
    await page.getByRole("button", { name: "Aktarımı yeniden dene" }).click();
    await expect(page.getByText("İş yeniden sıraya alındı.")).toBeVisible();
    expect(state.retries).toBe(1);

    await page.getByRole("row", { name: /ord_wait/ }).getByRole("button", { name: "Ayrıntı" }).click();
    await page.getByRole("button", { name: "Elle aktarıldı olarak işaretle" }).click();
    // Native required validation blocks an empty submit; nothing was sent.
    expect(state.manual).toBeNull();
    await page.getByLabel("ERP belge referansı").fill("DOC-77");
    await page.getByLabel("Elle aktarım notu (zorunlu)").fill("kısa");
    await page.getByRole("button", { name: "Elle aktarıldı olarak işaretle" }).click();
    await expect(page.locator(".admin-alert[role=alert]")).toContainText("en az 5 karakter");
    expect(state.manual).toBeNull();
    await page.getByLabel("Elle aktarım notu (zorunlu)").fill("Netsis'e elle girildi, fiş no kayıtta.");
    await page.getByRole("button", { name: "Elle aktarıldı olarak işaretle" }).click();
    await expect(page.getByRole("cell", { name: "DOC-77", exact: true })).toBeVisible();
    expect(state.manual).toEqual({ erpReference: "DOC-77", note: "Netsis'e elle girildi, fiş no kayıtta." });
    await page.screenshot({ path: `test-results/admin-erp-aktarim-${width}.png`, fullPage: true });
  });
}

test("SUPPORT reads the ERP export list but gets no write actions; CONTENT is blocked", async ({ page }) => {
  const state = await mockExports(page, "SUPPORT");
  await page.goto("/erp-aktarim");
  await expect(page.getByRole("heading", { name: "ERP sipariş aktarımı", level: 1 })).toBeVisible();
  await page.getByRole("row", { name: /ord_dead/ }).getByRole("button", { name: "Ayrıntı" }).click();
  await expect(page.getByText("Bu ekranda yalnızca görüntüleme yetkiniz var.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Aktarımı yeniden dene" })).toHaveCount(0);
  expect(state.retries).toBe(0);

  const content = await mockExports(page, "CONTENT");
  content.requests.length = 0;
  await page.goto("/erp-aktarim");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(content.requests.filter((path) => path.startsWith("order-exports"))).toEqual([]);
});

test("order detail shows the ERP export status block", async ({ page }) => {
  const state = await mockExports(page, "SUPPORT");
  await page.goto("/siparisler/ord_dead");
  await expect(page.getByRole("heading", { name: "ord_dead", exact: true })).toBeVisible();
  const block = page.getByRole("region", { name: "ERP aktarım durumu" });
  await expect(block.getByText("Takıldı (müdahale gerekli)")).toBeVisible();
  await expect(block.getByText("Son hata: ERP zaman aşımı")).toBeVisible();
  await expect(block.getByText("ERP bağlantısı yapılandırılmadı; sipariş sırada bekliyor.")).toBeVisible();
  expect(state.requests).toContain("order-exports/ord_dead");
});
