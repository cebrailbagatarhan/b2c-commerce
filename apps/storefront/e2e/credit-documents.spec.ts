import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Customer order detail with iade faturası / iptal belgesi (mock responses only: no backend, no credentials).
const order = (credits: unknown[], invoice: Record<string, unknown>) => ({
  order: { orderKey: "ord_credit", status: "PAID", fulfilmentStatus: "UNFULFILLED", currency: "TRY", grandTotal: 379.9, paidAt: "2026-10-01T09:00:00Z", createdAt: "2026-10-01T08:00:00Z", updatedAt: "2026-10-01T09:00:00Z" },
  lines: [], events: [], shipments: [], tracking: [], cancellationAllowed: false, processing: null,
  invoice, creditDocuments: credits,
});

for (const width of [320, 1440]) {
  test(`customer sees and downloads own credit documents at ${width}px`, async ({ page }) => {
    await page.route("**/api/account/orders/ord_credit", (route) => route.fulfill({ json: order([
      { documentKey: "icn_ready", kind: "RETURN", title: "İade faturası", status: "ISSUED", amount: 179.9, currency: "TRY", issuedAt: "2026-10-03T09:00:00Z", documentAvailable: true, message: "İade faturanız düzenlendi. Aşağıdan indirebilirsiniz." },
      { documentKey: "icn_wait", kind: "RETURN", title: "İade faturası", status: "PREPARING", amount: 20, currency: "TRY", issuedAt: null, documentAvailable: false, message: "İade faturanız hazırlanıyor." },
    ], { status: "ISSUED", documentAvailable: true, message: "Faturanız düzenlendi. Aşağıdan indirebilirsiniz." }) }));
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/hesabim/siparis/ord_credit");
    const credits = page.getByTestId("credit-document");
    await expect(credits).toHaveCount(2);
    await expect(credits.first()).toContainText("İade faturanız düzenlendi");
    await expect(page.getByTestId("credit-document-download")).toHaveCount(1);
    await expect(page.getByTestId("credit-document-download")).toHaveAttribute("href", "/api/account/orders/ord_credit/credit-documents/icn_ready/document");
    await expect(credits.nth(1)).toContainText("İade faturanız hazırlanıyor.");
    await expect(credits.nth(1).getByRole("link")).toHaveCount(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/customer-credit-documents-${width}.png`, fullPage: true });
  });
}

test("a voided invoice is explained and the cancellation document is offered", async ({ page }) => {
  await page.route("**/api/account/orders/ord_credit", (route) => route.fulfill({ json: order([
    { documentKey: "icx_ready", kind: "CANCEL", title: "Fatura iptal belgesi", status: "ISSUED", amount: 379.9, currency: "TRY", issuedAt: "2026-10-03T09:00:00Z", documentAvailable: true, message: "Faturanız iptal edildi. İptal belgesini aşağıdan indirebilirsiniz." },
  ], { status: "CANCELLED", documentAvailable: false, message: "Bu sipariş için düzenlenen fatura iptal edildi." }) }));
  await page.goto("/hesabim/siparis/ord_credit");
  await expect(page.getByTestId("invoice-message")).toContainText("fatura iptal edildi");
  await expect(page.getByTestId("invoice-download")).toHaveCount(0);
  await expect(page.getByTestId("credit-document")).toContainText("Fatura iptal belgesi");
  await expect(page.getByTestId("credit-document-download")).toHaveAttribute("href", "/api/account/orders/ord_credit/credit-documents/icx_ready/document");
});

test("orders without credit documents render exactly as before", async ({ page }) => {
  await page.route("**/api/account/orders/ord_credit", (route) => route.fulfill({ json: { ...order([], { status: "WAITING_PROVIDER", documentAvailable: false, message: "Faturanız henüz düzenlenmedi." }), creditDocuments: undefined } }));
  await page.goto("/hesabim/siparis/ord_credit");
  await expect(page.getByTestId("invoice-message")).toContainText("henüz düzenlenmedi");
  await expect(page.getByTestId("credit-document")).toHaveCount(0);
});
