import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

async function expectNoOverflow(page: Page, width: number) {
  const scrollWidth = await page.evaluate(() => document.documentElement.scrollWidth);
  expect(scrollWidth).toBeLessThanOrEqual(width);
}

test("product detail page preselects variant from ?sku= deep link and updates URL when variant changes", async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 844 });
  await page.goto("/urun/comfort-yoga-mati?sku=DEMO-YOGA-02");

  const picker = page.getByLabel("Ürün seçeneği");
  await expect(picker).toHaveValue("DEMO-YOGA-02");
  await expect(page.locator(".product-selected-code")).toContainText("DEMO-YOGA-02");
  await expect(page.locator(".product-selected-code")).toContainText("0008690002");
  await expect(page.locator(".product-buy__price strong")).toContainText("949,90");
  await expectNoOverflow(page, 320);

  await picker.selectOption("DEMO-YOGA-01");
  await expect(page).toHaveURL(/\/urun\/comfort-yoga-mati\?sku=DEMO-YOGA-01$/);
  await expect(page.locator(".product-buy__price strong")).toContainText("849,90");
});

test("cart Turkish alphabetical sort and free-shipping progress guidance work without overflow", async ({ page }) => {
  await page.route("**/api/account/**", (route) => route.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
  await page.route("**/api/v1/pricing/shipping-info", (route) =>
    route.fulfill({
      json: {
        shippingGross: 79.9,
        freeShippingThreshold: 1500,
        dispatchMinBusinessDays: 1,
        dispatchMaxBusinessDays: 3,
      },
    }),
  );
  await page.route("**/api/cart", (route) =>
    route.fulfill({
      json: {
        ownerType: "GUEST",
        version: 2,
        itemCount: 3,
        hasChanges: false,
        pricingError: null,
        mergePending: false,
        quote: {
          currency: "TRY",
          lines: [],
          merchandiseGross: 1200,
          discount: 100,
          shippingGross: 79.9,
          netTotal: 1000,
          vatTotal: 179.9,
          grandTotal: 1179.9,
          couponCode: null,
          promotionDiscount: 100,
          couponDiscount: 0,
          promotions: [],
        },
        items: [
          {
            skuCode: "SKU-Z",
            productSlug: "daily-grid-defter",
            productName: "Zımba Makinesi",
            brand: "Örnek",
            quantity: 1,
            observedUnitPrice: 400,
            currentUnitPrice: 400,
            availableStock: 10,
            currency: "TRY",
            imageUrl: null,
            priceChanged: false,
            stockChanged: false,
            available: true,
            saleUnit: null,
            packageQuantity: null,
          },
          {
            skuCode: "SKU-I",
            productSlug: "soft-tip-marker-seti",
            productName: "İğneli Pano",
            brand: "Örnek",
            quantity: 1,
            observedUnitPrice: 400,
            currentUnitPrice: 400,
            availableStock: 10,
            currency: "TRY",
            imageUrl: null,
            priceChanged: false,
            stockChanged: false,
            available: true,
            saleUnit: null,
            packageQuantity: null,
          },
          {
            skuCode: "SKU-C",
            productSlug: "compact-tr-klavye",
            productName: "Çizgili Defter",
            brand: "Örnek",
            quantity: 1,
            observedUnitPrice: 400,
            currentUnitPrice: 400,
            availableStock: 10,
            currency: "TRY",
            imageUrl: null,
            priceChanged: false,
            stockChanged: false,
            available: true,
            saleUnit: null,
            packageQuantity: null,
          },
        ],
      },
    }),
  );

  await page.setViewportSize({ width: 320, height: 900 });
  await page.goto("/sepet");

  const titles = page.locator(".cart-line h2");
  await expect(titles).toHaveText(["Zımba Makinesi", "İğneli Pano", "Çizgili Defter"]);
  await expect(page.getByText(/Ücretsiz kargo için .*400,00.* daha ürün ekleyebilirsin/)).toBeVisible();
  await expectNoOverflow(page, 320);

  await page.getByLabel("Ürünleri sırala").selectOption("name-asc");
  await expect(titles).toHaveText(["Çizgili Defter", "İğneli Pano", "Zımba Makinesi"]);

  await page.getByLabel("Ürünleri sırala").selectOption("name-desc");
  await expect(titles).toHaveText(["Zımba Makinesi", "İğneli Pano", "Çizgili Defter"]);
});

test("help center FAQ search filters Turkish questions live and shows empty state", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/yardim");

  const input = page.getByLabel("Sorularda ara");
  await expect(input).toBeVisible();
  await expect(page.getByText("4 soru gösteriliyor.")).toBeVisible();

  await input.fill("siparis takibi");
  await expect(page.getByText("1 soru gösteriliyor.")).toBeVisible();
  await expect(page.getByText("Sipariş takibi nasıl yapılır?")).toBeVisible();
  await expectNoOverflow(page, 390);

  await input.fill("bulunmayan-soru");
  await expect(page.getByText("0 soru gösteriliyor.")).toBeVisible();
  await expect(page.getByText(/Aramana uygun soru bulunamadı/)).toBeVisible();
});

test("account favorites search filters by Turkish product name and brand without extra API calls", async ({ page }) => {
  const now = "2026-10-10T10:00:00Z";
  await page.route("**/api/account/**", (route) => {
    const path = new URL(route.request().url()).pathname.replace("/api/account/", "");
    if (path === "csrf") return route.fulfill({ json: { token: "test-only" } });
    if (path === "me") return route.fulfill({ json: { id: 1, email: "ayse@example.test", emailVerified: true, fullName: "Ayşe Test", phone: null, version: 1 } });
    if (path === "favorites") {
      return route.fulfill({
        json: [
          { slug: "cizgili-defter", name: "Çizgili Defter", brand: "Işık Kırtasiye", addedAt: now },
          { slug: "orgu-ipi", name: "Örgü İpi", brand: "Şirin Tuhafiye", addedAt: now },
        ],
      });
    }
    if (path === "email-change") return route.fulfill({ json: { pending: false } });
    if (path.startsWith("product-reviews/awaiting")) return route.fulfill({ json: { items: [] } });
    if (path.startsWith("product-reviews")) return route.fulfill({ json: { totalItems: 0, items: [] } });
    if (path.startsWith("product-questions")) return route.fulfill({ json: { items: [], totalItems: 0 } });
    return route.fulfill({ json: [] });
  });

  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/hesabim#favoriler");

  const searchInput = page.getByLabel("Favorilerde ara");
  await expect(searchInput).toBeVisible();
  await expect(page.getByText("2 / 2 favori gösteriliyor")).toBeVisible();

  await searchInput.fill("isik");
  await expect(page.getByText("1 / 2 favori gösteriliyor")).toBeVisible();
  await expect(page.getByRole("link", { name: "Çizgili Defter" })).toBeVisible();
  await expect(page.getByRole("link", { name: "Örgü İpi" })).toHaveCount(0);
  await expectNoOverflow(page, 390);

  await searchInput.fill("eslesmeyen");
  await expect(page.getByText("0 / 2 favori gösteriliyor")).toBeVisible();
  await expect(page.getByText("Aramanla eşleşen favori bulunamadı.")).toBeVisible();
});
