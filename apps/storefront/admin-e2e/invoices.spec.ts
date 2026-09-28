import { expect, test, type Page } from "@playwright/test";

async function mockInvoices(page: Page, role = "ADMIN") {
  const state = { prepared: false, attempts: 0, fail: false, invoiceReads: 0 };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("/auth/me")) return route.fulfill({ json: { id: 1, email: "invoice@example.test", roles: [role] } });
    if (path.endsWith("/invoices/ord_ready/prepare")) {
      state.attempts++;
      if (state.fail) return route.fulfill({ status: 503, json: { error: "Hazırlık geçici olarak kullanılamıyor." } });
      state.prepared = true;
      return route.fulfill({ json: { status: "WAITING_PROVIDER", documentAvailable: false, message: "Bekleniyor" } });
    }
    if (path.endsWith("/invoices")) {
      state.invoiceReads++;
      return route.fulfill({ json: { providerConfigured: false, issuanceEnabled: false, message: "Entegratör bağlanmadı. Hazırlık kaydı fatura kesmez veya göndermez.", items: [
        { orderKey: "ord_ready", grandTotal: 100.5, currency: "TRY", paidAt: "2026-09-28T08:00:00Z", billingType: "BUSINESS", companyName: "Test Şirketi", status: state.prepared ? "WAITING_PROVIDER" : "NOT_PREPARED", preparedAt: null },
        { orderKey: "ord_legacy", grandTotal: 200, currency: "TRY", paidAt: null, billingType: null, companyName: null, status: "NEEDS_INFORMATION", preparedAt: null },
      ] } });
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
    await expect(page.getByRole("button", { name: "Fatura kes", exact: true })).toBeDisabled();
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
    expect(state.attempts).toBe(2);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/invoices-${width}.png`, fullPage: true });
  });
}

test("invoice page blocks support role without reading invoice data", async ({ page }) => {
  const state = await mockInvoices(page, "SUPPORT");
  await page.goto("/faturalar");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(state.invoiceReads).toBe(0);
  await expect(page.getByRole("button", { name: "Fatura kes", exact: true })).toHaveCount(0);
});
