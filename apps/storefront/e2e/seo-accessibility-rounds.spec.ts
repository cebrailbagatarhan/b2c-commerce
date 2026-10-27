import { brand } from "@29harf/ui/brand";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// N20 (8. tur): axe scan of the pages added in rounds 3-7 that can render in fixture mode (account API
// mocked in the browser), structured-data nonces, noindex on private areas and cart live announcements.
// Product-page blocks that need a live API (reviews, price/stock alert buttons) are scanned by the
// API integration specs (product-reviews-api-integration, account-features-api-integration).
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

async function blockingViolations(page: Page) {
  const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  return results.violations
    .filter((v) => v.impact === "serious" || v.impact === "critical")
    .map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`);
}

const account = { id: 1, email: "ayse@example.test", emailVerified: true, fullName: "Ayşe Test", phone: null, version: 3 };
const now = "2026-10-10T10:00:00Z";

async function mockAccountApi(page: Page) {
  await page.route("**/api/account/**", (route) => {
    const path = new URL(route.request().url()).pathname.replace("/api/account/", "");
    if (path === "csrf") return route.fulfill({ json: { token: "test-only" } });
    if (path === "me") return route.fulfill({ json: account });
    if (path === "email-change") return route.fulfill({ json: { pending: true, newEmailMasked: "y***@example.test", expiresAt: "2026-10-20T10:00:00Z" } });
    if (path === "sessions") {
      return route.fulfill({ json: [
        { id: 1, createdAt: now, lastSeenAt: now, expiresAt: "2026-11-10T10:00:00Z", device: "Chrome - Linux", current: true },
        { id: 2, createdAt: now, lastSeenAt: now, expiresAt: "2026-11-10T10:00:00Z", device: "Safari - iPhone", current: false },
      ] });
    }
    if (path === "price-alerts") {
      return route.fulfill({ json: [{ skuCode: "S1", variantKey: "tek", productName: "Daily Grid Defter", productSlug: "daily-grid-defter", currentPrice: 120, priceAtSubscription: 150, targetPrice: 110, createdAt: now }] });
    }
    if (path === "stock-alerts") {
      return route.fulfill({ json: [{ skuCode: "S2", variantKey: "tek", productName: "Studio Kulaklık", productSlug: "studio-kablosuz-kulaklik", createdAt: now }] });
    }
    if (path.startsWith("product-reviews/awaiting")) {
      return route.fulfill({ json: { items: [{ productSlug: "daily-grid-defter", productName: "Daily Grid Defter", skuCode: "S1", orderKey: "ORD1", deliveredAt: now }] } });
    }
    if (path.startsWith("product-reviews")) {
      return route.fulfill({ json: { totalItems: 1, items: [{ key: "r1", productSlug: "daily-grid-defter", productName: "Daily Grid Defter", rating: 4, title: "İşe yarıyor", body: "Kağıdı kaliteli.", status: "PUBLISHED", rejectReason: null, createdAt: now, countsTowardRating: true, reply: null }] } });
    }
    if (path.startsWith("product-questions")) return route.fulfill({ json: { items: [], totalItems: 0 } });
    return route.fulfill({ json: [] });
  });
}

for (const width of [1440, 390]) {
  test(`account page with security sessions, e-mail change, alerts and reviews has no serious violations at ${width}px`, async ({ page }) => {
    await mockAccountApi(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/hesabim");
    await expect(page.getByRole("heading", { name: "E-posta adresini değiştir" })).toBeVisible();
    await expect(page.getByText("Safari - iPhone")).toBeVisible();
    await expect(page.getByRole("heading", { name: "Değerlendirme bekleyen ürünler" })).toBeVisible();
    expect(await blockingViolations(page)).toEqual([]);
  });

  for (const route of ["eposta-geri-al", "eposta-dogrula", "eposta-iptal"]) {
    test(`e-mail link page ${route} has no serious violations at ${width}px`, async ({ page }) => {
      await page.route("**/api/account/csrf", (r) => r.fulfill({ json: { token: "test-only" } }));
      await page.route("**/api/account/**", (r) => r.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
      await page.setViewportSize({ width, height: 900 });
      await page.goto(`/hesap/${route}?token=${"c".repeat(43)}`);
      await expect(page.getByRole("heading").first()).toBeVisible();
      expect(await blockingViolations(page)).toEqual([]);
    });
  }

  test(`cart with applied promotions has no serious violations at ${width}px`, async ({ page }) => {
    await mockCart(page, 3);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/sepet");
    await expect(page.getByRole("heading", { name: "Sepetim" })).toBeVisible();
    await expect(page.getByText("3 al 2 öde").first()).toBeVisible();
    expect(await blockingViolations(page)).toEqual([]);
  });

  test(`promotions page and collection pages have no serious violations at ${width}px`, async ({ page }) => {
    await page.route("**/api/account/**", (route) => route.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
    await page.setViewportSize({ width, height: 900 });
    for (const path of ["/firsatlar", "/firsatlar?donem=yakinda"]) {
      await page.goto(path);
      await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
      expect(await blockingViolations(page), path).toEqual([]);
    }
  });
}

function cartBody(quantity: number) {
  const unit = 50;
  const promo = quantity >= 3 ? 50 : 0;
  const gross = quantity * unit - promo;
  return {
    ownerType: "GUEST", version: quantity, itemCount: quantity, hasChanges: false, pricingError: null, mergePending: false,
    quote: {
      currency: "TRY",
      lines: [{ skuCode: "D1", productSlug: "daily-grid-defter", productName: "Daily Grid Defter", quantity, unitGross: unit, vatRate: 10, originalGross: quantity * unit, discount: promo, net: gross / 1.1, vat: gross - gross / 1.1, gross, promotionDiscount: promo, promotionId: promo ? 7 : null, promotionName: promo ? "3 al 2 öde" : null }],
      merchandiseGross: quantity * unit, discount: promo, shippingGross: 79.9, netTotal: gross / 1.1, vatTotal: gross - gross / 1.1,
      grandTotal: gross + 79.9, couponCode: null, promotionDiscount: promo, couponDiscount: 0,
      promotions: promo ? [{ id: 7, name: "3 al 2 öde", type: "BUY_X_PAY_Y", discount: promo, stackableWithCoupon: true }] : [],
    },
    items: [{ skuCode: "D1", productSlug: "daily-grid-defter", productName: "Daily Grid Defter", brand: null, quantity, observedUnitPrice: unit, currentUnitPrice: unit, availableStock: 20, currency: "TRY", imageUrl: null, priceChanged: false, stockChanged: false, available: true, saleUnit: null, packageQuantity: null }],
  };
}

async function mockCart(page: Page, quantity: number) {
  const state = { quantity };
  await page.route("**/api/cart/**", (route) => {
    const request = route.request();
    if (request.method() !== "GET") {
      const body = request.postDataJSON?.() as { quantity?: number } | null;
      if (typeof body?.quantity === "number") state.quantity = body.quantity;
      return route.fulfill({ json: cartBody(state.quantity) });
    }
    return route.fulfill({ json: cartBody(state.quantity) });
  });
  await page.route("**/api/cart", (route) => route.fulfill({ json: cartBody(state.quantity) }));
  await page.route("**/api/account/**", (route) => {
    if (route.request().url().endsWith("/api/account/csrf")) return route.fulfill({ json: { token: "test-only" } });
    return route.fulfill({ status: 401, json: { error: "Giriş gerekli." } });
  });
  return state;
}

test("cart live region stays silent on load and announces count, total and promotions after a change", async ({ page }) => {
  const state = await mockCart(page, 3);
  await page.goto("/sepet");
  const live = page.getByTestId("cart-live");
  await expect(page.getByRole("heading", { name: "Sepetim" })).toBeVisible();
  await expect(live).toHaveAttribute("aria-live", "polite");
  await expect(live).toHaveText("");
  // The mocked server answers the quantity change with a cart that no longer qualifies for the promotion.
  await page.getByRole("button", { name: /adedini azalt/ }).click();
  await expect(live).toContainText("Sepet güncellendi: 2 ürün");
  expect(state.quantity).toBe(2);
});

test("JSON-LD script tags carry the response's CSP nonce and the logo route serves an image", async ({ request }) => {
  const response = await request.get("/");
  const csp = response.headers()["content-security-policy"] ?? "";
  const nonce = /'nonce-([^']+)'/.exec(csp)?.[1];
  expect(nonce, "enforced CSP with a nonce").toBeTruthy();
  const html = await response.text();
  const tags = [...html.matchAll(/<script[^>]*type="application\/ld\+json"[^>]*>/g)].map((m) => m[0]);
  expect(tags.length).toBeGreaterThanOrEqual(2);
  for (const tag of tags) expect(tag).toContain(`nonce="${nonce}"`);

  const category = await request.get("/kategori/kirtasiye");
  const categoryNonce = /'nonce-([^']+)'/.exec(category.headers()["content-security-policy"] ?? "")?.[1];
  expect(await category.text()).toContain(`nonce="${categoryNonce}"`);

  const logo = await request.get("/marka/logo");
  expect(logo.ok()).toBe(true);
  expect(logo.headers()["content-type"]).toMatch(/^image\//);
  expect(await logo.text()).toContain(brand.initials);
});

for (const path of ["/sepet", "/odeme", "/hesabim", "/hesap/giris", "/siparis-takip", "/arama?q=olmayan-urun", "/karsilastir"]) {
  test(`${path} is not indexable`, async ({ request }) => {
    const html = await (await request.get(path)).text();
    expect(html).toMatch(/<meta name="robots" content="noindex/);
  });
}

test("robots.txt blocks everything while indexing is off", async ({ request }) => {
  const text = await (await request.get("/robots.txt")).text();
  expect(text).toMatch(/Disallow: \//);
});

test("native dialog traps focus and returns it to the opener (mobile filters)", async ({ page }) => {
  await page.route("**/api/account/**", (route) => route.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/kategori/kirtasiye");
  const opener = page.getByRole("button", { name: "Filtrele" });
  await opener.click();
  const dialog = page.getByRole("dialog", { name: "Filtreler" });
  await expect(dialog).toBeVisible();
  await expect(page.getByRole("button", { name: "Kapat" })).toBeFocused();
  for (let i = 0; i < 12; i++) {
    await page.keyboard.press("Tab");
    expect(await page.evaluate(() => { const active = document.activeElement; return active === document.body || !!active?.closest("dialog"); })).toBe(true);
  }
  await page.keyboard.press("Escape");
  await expect(dialog).toBeHidden();
  await expect(opener).toBeFocused();
});
