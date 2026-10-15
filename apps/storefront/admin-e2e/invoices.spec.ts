import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

type Item = {
  orderKey: string; grandTotal: number; currency: string; paidAt: string | null; billingType: string | null;
  companyName: string | null; status: string; preparedAt: string | null;
  documentStatus?: string | null; documentNumber?: string | null; ettn?: string | null;
  errorClass?: string | null; errorCode?: string | null; attempts?: number | null; issuedAt?: string | null;
};

async function mockInvoices(page: Page, options: { role?: string; providerConfigured?: boolean; items?: Item[] } = {}) {
  const role = options.role ?? "ADMIN";
  const state = {
    prepared: false, attempts: 0, fail: false, invoiceReads: 0,
    requests: [] as string[], bodies: {} as Record<string, unknown>,
    items: options.items ?? [
      { orderKey: "ord_ready", grandTotal: 100.5, currency: "TRY", paidAt: "2026-09-28T08:00:00Z", billingType: "BUSINESS", companyName: "Test Şirketi", status: "NOT_PREPARED", preparedAt: null },
      { orderKey: "ord_legacy", grandTotal: 200, currency: "TRY", paidAt: null, billingType: null, companyName: null, status: "NEEDS_INFORMATION", preparedAt: null },
    ] as Item[],
  };
  const providerConfigured = options.providerConfigured ?? false;
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path.endsWith("/auth/me")) return route.fulfill({ json: { id: 1, email: "invoice@example.test", roles: [role] } });
    state.requests.push(`${request.method()} ${path.replace("/api/admin/", "")}`);
    const action = path.match(/\/invoices\/([^/]+)\/(prepare|issue|retry|billing-correction)$/);
    if (action) {
      const [, orderKey, name] = action;
      state.bodies[`${name}:${orderKey}`] = request.postDataJSON();
      const item = state.items.find((row) => row.orderKey === orderKey)!;
      if (name === "prepare") {
        state.attempts++;
        if (state.fail) return route.fulfill({ status: 503, json: { error: "Hazırlık geçici olarak kullanılamıyor." } });
        item.status = "WAITING_PROVIDER";
        return route.fulfill({ json: { status: "WAITING_PROVIDER", documentAvailable: false, message: "Bekleniyor" } });
      }
      if (name === "issue") { item.documentStatus = "PENDING"; return route.fulfill({ json: { changed: true, status: "PENDING" } }); }
      if (name === "retry") { item.documentStatus = "PENDING"; item.errorClass = null; item.errorCode = null; return route.fulfill({ json: { changed: true, status: "PENDING" } }); }
      if ((request.postDataJSON() as { reason: string }).reason.includes("hata")) {
        return route.fulfill({ status: 409, json: { error: "Fatura düzenlendikten sonra fatura bilgisi değiştirilemez." } });
      }
      item.status = "WAITING_PROVIDER"; item.billingType = "INDIVIDUAL";
      return route.fulfill({ json: { changed: true, changedFields: ["type"], preparationStatus: "WAITING_PROVIDER" } });
    }
    if (path.endsWith("/invoices")) {
      state.invoiceReads++;
      return route.fulfill({ json: {
        providerConfigured, issuanceEnabled: providerConfigured,
        message: providerConfigured ? "Fatura sağlayıcısı etkin. Fatura kesme isteği kuyruğa alınır; belge işçi tarafından düzenlenir." : "Entegratör bağlanmadı. Hazırlık kaydı fatura kesmez veya göndermez.",
        items: state.items,
      } });
    }
    return route.fulfill({ status: 404 });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`invoice preparation page stays honest and usable at ${width}px`, async ({ page }) => {
    const state = await mockInvoices(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/faturalar");
    await expect(page.getByRole("heading", { name: "Fatura hazırlığı" })).toBeVisible();
    await expect(page.getByRole("button", { name: "Fatura kes", exact: true })).toHaveCount(0);
    await expect(page.getByText(/Hazırlık kaydı fatura kesmez/)).toBeVisible();
    await page.getByLabel("Hazırlık durumu").selectOption("NEEDS_INFORMATION");
    await expect(page.getByRole("cell", { name: "ord_legacy", exact: true })).toBeVisible();
    await expect(page.getByRole("cell", { name: "ord_ready", exact: true })).toHaveCount(0);
    await page.getByLabel("Hazırlık durumu").selectOption("ALL");
    state.fail = true;
    await page.getByRole("button", { name: "Hazırlık kaydı oluştur" }).click();
    await expect(page.locator(".admin-alert[role=alert]")).toContainText("geçici olarak");
    state.fail = false;
    await page.getByRole("button", { name: "Hazırlık kaydı oluştur" }).click();
    await expect(page.getByRole("cell", { name: "Entegratör bekleniyor", exact: true })).toBeVisible();
    await expect(page.getByRole("button", { name: "Hazırlık kaydı oluştur" })).toHaveCount(0);
    // Prepared but the provider is disabled: no issue button, only an honest waiting note.
    await expect(page.getByRole("button", { name: "Fatura kes", exact: true })).toHaveCount(0);
    await expect(page.getByText("Bağlantı bekleniyor.")).toBeVisible();
    expect(state.attempts).toBe(2);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/invoices-${width}.png`, fullPage: true });
  });
}

test("invoice page blocks support role without reading invoice data", async ({ page }) => {
  const state = await mockInvoices(page, { role: "SUPPORT" });
  await page.goto("/faturalar");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(state.invoiceReads).toBe(0);
  await expect(page.getByRole("button", { name: "Fatura kes", exact: true })).toHaveCount(0);
});

const documentItems: Item[] = [
  { orderKey: "ord_ready", grandTotal: 100.5, currency: "TRY", paidAt: "2026-09-28T08:00:00Z", billingType: "INDIVIDUAL", companyName: null, status: "WAITING_PROVIDER", preparedAt: "2026-09-28T08:01:00Z" },
  { orderKey: "ord_failed", grandTotal: 50, currency: "TRY", paidAt: "2026-09-28T08:00:00Z", billingType: "INDIVIDUAL", companyName: null, status: "WAITING_PROVIDER", preparedAt: "2026-09-28T08:01:00Z",
    documentStatus: "REJECTED", errorClass: "REJECTED", errorCode: "fake_rejected", attempts: 1 },
  { orderKey: "ord_done", grandTotal: 75, currency: "TRY", paidAt: "2026-09-28T08:00:00Z", billingType: "INDIVIDUAL", companyName: null, status: "WAITING_PROVIDER", preparedAt: "2026-09-28T08:01:00Z",
    documentStatus: "ISSUED", documentNumber: "DEMO000000001", ettn: "8a1b3b0e-0000-4000-8000-000000000001", issuedAt: "2026-09-28T09:00:00Z" },
];

test("configured provider: manual issue, retry with error class and document download", async ({ page }) => {
  const state = await mockInvoices(page, { providerConfigured: true, items: structuredClone(documentItems) });
  await page.goto("/faturalar");
  await expect(page.getByText(/Fatura sağlayıcısı etkin/)).toBeVisible();

  const ready = page.getByRole("row", { name: /ord_ready/ });
  const failed = page.getByRole("row", { name: /ord_failed/ });
  const done = page.getByRole("row", { name: /ord_done/ });
  await expect(failed).toContainText("Hata sınıfı: REJECTED (fake_rejected)");
  await expect(failed).toContainText("Deneme: 1");
  await expect(done).toContainText("No: DEMO000000001");
  await expect(done).toContainText("ETTN: 8a1b3b0e-0000-4000-8000-000000000001");
  await expect(done.getByRole("link", { name: "PDF indir" })).toHaveAttribute("href", "/api/admin/invoices/ord_done/document?format=pdf");
  await expect(done.getByRole("link", { name: "XML indir" })).toHaveAttribute("href", "/api/admin/invoices/ord_done/document?format=xml");
  await expect(done.getByRole("button", { name: "Yeniden dene" })).toHaveCount(0);
  await expect(done.getByRole("button", { name: "Fatura bilgisini düzelt" })).toHaveCount(0);

  await ready.getByRole("button", { name: "Fatura kes", exact: true }).click();
  await expect.poll(() => state.requests.includes("POST invoices/ord_ready/issue")).toBe(true);
  await expect(page.getByRole("status").filter({ hasText: "ord_ready için fatura isteği kuyruğa alındı." })).toBeVisible();
  await expect(ready).toContainText("Sırada");
  await expect(ready.getByRole("button", { name: "Fatura kes", exact: true })).toHaveCount(0);

  await failed.getByRole("button", { name: "Yeniden dene" }).click();
  await expect.poll(() => state.requests.includes("POST invoices/ord_failed/retry")).toBe(true);
  await expect(failed).toContainText("Sırada");
  await expect(failed).not.toContainText("Hata sınıfı");
});

test("admin corrects missing invoice information with a reason; management cannot", async ({ page }) => {
  const state = await mockInvoices(page, { providerConfigured: true });
  await page.goto("/faturalar");
  const legacy = page.getByRole("row", { name: /ord_legacy/ });
  await legacy.getByRole("button", { name: "Fatura bilgisini düzelt" }).click();
  const form = page.getByRole("form", { name: "ord_legacy fatura bilgisi düzeltme" });
  await expect(form).toBeVisible();
  await form.getByLabel("Fatura türü").selectOption("BUSINESS");
  await form.getByLabel("Ticari unvan").fill("Düzeltme Ltd.");
  await form.getByLabel("Vergi dairesi").fill("Konak");
  await form.getByLabel("Vergi / T.C. kimlik numarası").fill("1234567890");
  await form.getByLabel("Düzeltme gerekçesi").fill("hata: müşteri e-postayla kurumsal fatura istedi");
  await form.getByRole("button", { name: "Düzeltmeyi kaydet" }).click();
  await expect(form.getByRole("alert")).toContainText("değiştirilemez");

  await form.getByLabel("Düzeltme gerekçesi").fill("Müşteri e-postayla kurumsal fatura istedi, dekont doğrulandı.");
  await form.getByRole("button", { name: "Düzeltmeyi kaydet" }).click();
  await expect.poll(() => state.requests.filter((r) => r === "POST invoices/ord_legacy/billing-correction").length).toBe(2);
  expect(state.bodies["billing-correction:ord_legacy"]).toMatchObject({
    type: "BUSINESS", companyName: "Düzeltme Ltd.", taxOffice: "Konak", taxId: "1234567890",
    reason: "Müşteri e-postayla kurumsal fatura istedi, dekont doğrulandı.",
  });
  await expect(page.getByRole("status").filter({ hasText: "fatura bilgisi düzeltildi" })).toBeVisible();
  await expect(page.getByRole("form", { name: "ord_legacy fatura bilgisi düzeltme" })).toHaveCount(0);
  await expect(legacy.getByRole("button", { name: "Fatura kes", exact: true })).toBeVisible();
});

test("management sees invoice status but no correction action", async ({ page }) => {
  await mockInvoices(page, { role: "MANAGEMENT", providerConfigured: true });
  await page.goto("/faturalar");
  await expect(page.getByRole("heading", { name: "Fatura hazırlığı" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Fatura bilgisini düzelt" })).toHaveCount(0);
  await expect(page.getByText("Bilgiler yönetici tarafından düzeltilmeli.")).toBeVisible();
});
