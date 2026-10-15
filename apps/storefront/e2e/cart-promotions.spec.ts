import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const longName = "Kırtasiye ve okul gereçlerinde sepette geçerli çok uzun adlı 3 al 2 öde kampanyası";

function cart(withPromotions: boolean) {
  const quote = {
    currency: "TRY",
    lines: [{
      skuCode: "DEFTER-1", productSlug: "daily-grid-spiralli-defter", productName: "Daily Grid Spiralli Defter",
      quantity: 3, unitGross: 50, vatRate: 10, originalGross: 150,
      discount: withPromotions ? 60 : 0, net: 81.82, vat: 8.18, gross: withPromotions ? 90 : 150,
      promotionDiscount: withPromotions ? 50 : 0, promotionId: withPromotions ? 7 : null,
      promotionName: withPromotions ? longName : null,
    }],
    merchandiseGross: 150,
    discount: withPromotions ? 60 : 0,
    shippingGross: 79.9,
    netTotal: 148.4,
    vatTotal: 21.5,
    grandTotal: withPromotions ? 169.9 : 229.9,
    couponCode: withPromotions ? "YAZ10" : null,
    promotionDiscount: withPromotions ? 50 : 0,
    couponDiscount: withPromotions ? 10 : 0,
    promotions: withPromotions
      ? [{ id: 7, name: longName, type: "BUY_X_PAY_Y", discount: 50, stackableWithCoupon: true }]
      : [],
  };
  return {
    ownerType: "GUEST", version: 4, itemCount: 3, quote, hasChanges: false, pricingError: null, mergePending: false,
    items: [{
      skuCode: "DEFTER-1", productSlug: "daily-grid-spiralli-defter", productName: "Daily Grid Spiralli Defter",
      brand: null, quantity: 3, observedUnitPrice: 50, currentUnitPrice: 50, availableStock: 20, currency: "TRY",
      imageUrl: null, priceChanged: false, stockChanged: false, available: true, saleUnit: null, packageQuantity: null,
    }],
  };
}

async function mockCart(page: Page, withPromotions: boolean) {
  await page.route("**/api/cart", (route) => route.fulfill({ json: cart(withPromotions) }));
  await page.route("**/api/account/**", (route) => route.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
}

test("cart summary lists applied promotions by name and the coupon share separately", async ({ page }) => {
  await mockCart(page, true);
  await page.setViewportSize({ width: 1280, height: 900 });
  await page.goto("/sepet");
  const summary = page.locator(".cart-summary");
  await expect(summary.getByText(longName)).toBeVisible();
  await expect(summary.locator("[data-promotion-id='7'] strong")).toHaveText(/−.*50,00/);
  await expect(summary.getByText("Kupon (YAZ10)")).toBeVisible();
  await expect(summary.getByText("Kupon (YAZ10)").locator("xpath=following-sibling::strong")).toHaveText(/−.*10,00/);
  await expect(summary.getByText("İndirim", { exact: true })).toHaveCount(0);
  await expect(summary.locator(".cart-summary__total strong")).toHaveText(/169,90/);
});

test("a quote without promotions keeps the single discount line", async ({ page }) => {
  const plain = cart(false);
  plain.quote.discount = 20;
  plain.quote.grandTotal = 209.9;
  await page.route("**/api/cart", (route) => route.fulfill({ json: plain }));
  await page.route("**/api/account/**", (route) => route.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
  await page.goto("/sepet");
  await expect(page.locator(".cart-summary").getByText("İndirim", { exact: true })).toBeVisible();
  await expect(page.locator("[data-promotion-id]")).toHaveCount(0);
});

test("long promotion names wrap inside the summary at 320px without horizontal scroll", async ({ page }) => {
  await mockCart(page, true);
  await page.setViewportSize({ width: 320, height: 800 });
  await page.goto("/sepet");
  await expect(page.locator(".cart-summary").getByText(longName)).toBeVisible();
  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
  expect(overflow).toBeLessThanOrEqual(0);
  const box = await page.locator("[data-promotion-id='7']").boundingBox();
  expect(box).not.toBeNull();
  expect(box!.x + box!.width).toBeLessThanOrEqual(320);
});
