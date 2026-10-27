import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

for (const width of [320, 1440]) {
  test(`checkout billing profile validation and switching at ${width}px`, async ({ page }) => {
    let submitted: Record<string, unknown> | null = null;
    const draft = { step: "ADDRESS", shippingAddressId: 1, billingAddressId: 1, shippingMethod: null, couponCode: null, shippingOptions: [], quote: null, quoteChanged: false, previousQuotedGrandTotal: null, message: null, termsConfigured: false, termsVersion: null, termsAccepted: false, readyForPayment: false, paymentProviderReady: false, expiresAt: "2026-10-01T00:00:00Z" };
    await page.route("**/api/account/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
    await page.route("**/api/account/addresses", (route) => route.fulfill({ json: [{ id: 1, label: "Ev", recipientName: "Test Müşteri", phone: "5550000000", addressLine1: "Test Mahallesi", district: "Konak", city: "İzmir", postalCode: "35000", defaultShipping: true, defaultBilling: true }] }));
    await page.route("**/api/checkout", (route) => route.fulfill({ json: draft }));
    await page.route("**/api/checkout/addresses", (route) => {
      submitted = route.request().postDataJSON();
      return route.fulfill({ json: { ...draft, step: "DELIVERY", billingProfile: submitted?.billingProfile } });
    });
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/odeme");
    await page.getByRole("radio", { name: "Kurumsal", exact: true }).check();
    await page.getByRole("button", { name: "Teslimata devam et" }).click();
    expect(submitted).toBeNull();
    await page.getByLabel("Ticari unvan").fill("Test Şirketi");
    await page.getByLabel("Vergi dairesi", { exact: true }).fill("Test Dairesi");
    await page.getByLabel("Vergi / T.C. kimlik numarası").fill("123");
    await page.getByRole("button", { name: "Teslimata devam et" }).click();
    expect(submitted).toBeNull();
    await page.getByLabel("Vergi / T.C. kimlik numarası").fill("0123456789");
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/billing-profile-${width}.png`, fullPage: true });
    await page.getByRole("radio", { name: "Bireysel", exact: true }).check();
    await expect(page.getByLabel("Ticari unvan")).toHaveCount(0);
    await expect(page.getByLabel("T.C. kimlik numarası (isteğe bağlı)")).toHaveValue("");
    await page.getByRole("button", { name: "Teslimata devam et" }).click();
    await expect(page.getByRole("heading", { name: "Teslimat ve kupon" })).toBeVisible();
    expect(submitted).toMatchObject({ billingProfile: { type: "INDIVIDUAL", companyName: null, taxOffice: null, taxId: null } });
  });
}
