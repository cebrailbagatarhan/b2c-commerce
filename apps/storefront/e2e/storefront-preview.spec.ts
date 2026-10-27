import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

test("desktop storefront home to category to product", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.goto("/");
  await expect(page.getByRole("heading", { name: /günlük hayatına.*küçük bir yenilik/i })).toBeVisible();
  await expect(page.getByText("Test mağazası").first()).toBeVisible();
  await page.screenshot({ path: "test-results/storefront-home-1440.png", fullPage: true });

  await page.getByRole("link", { name: /kırtasiye/i }).first().click();
  await expect(page.getByRole("heading", { name: "Kırtasiye" })).toBeVisible();
  await page.getByRole("link", { name: /daily grid spiralli defter ürününü incele/i }).click();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter" })).toBeVisible();
  await expect(page.getByRole("complementary").getByText(/bu görsel önizlemede sepete ekleme kapalıdır/i)).toBeVisible();
  await page.screenshot({ path: "test-results/storefront-product-1440.png", fullPage: true });
});

test("mobile category filter, empty state and product sticky action", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/kategori/kirtasiye");
  await page.getByRole("button", { name: "Filtrele" }).click();
  const filterDialog = page.getByRole("dialog", { name: "Filtreler" });
  await expect(filterDialog).toBeVisible();
  await filterDialog.getByLabel("Ürünlerde ara").fill("olmayan-urun");
  await filterDialog.getByRole("button", { name: "Sonuçları göster" }).click();
  await expect(page.getByRole("heading", { name: /aramana uygun ürün bulunamadı/i })).toBeVisible();
  await page.screenshot({ path: "test-results/storefront-category-empty-390.png", fullPage: true });

  await page.goto("/urun/daily-grid-defter");
  await expect(page.locator(".mobile-buybar:visible")).toBeVisible();
  await expect(page.locator(".mobile-buybar:visible").getByRole("button", { name: "Kapalı" })).toBeDisabled();
  await expect(page.getByRole("complementary").getByText(/bu görsel önizlemede sepete ekleme kapalıdır/i)).toBeVisible();
  await page.screenshot({ path: "test-results/storefront-product-mobile-390.png", fullPage: true });
});

test("category controlled error state", async ({ page }) => {
  await page.goto("/kategori/kirtasiye?state=error");
  await expect(page.getByRole("heading", { name: /kategori şu anda görüntülenemiyor/i })).toBeVisible();
});


test("global search keeps filters in URL", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/");
  const search = page.getByRole("combobox", { name: /ürün, kategori veya marka ara/i });
  await search.fill("defter");
  await search.press("Enter");

  await expect(page).toHaveURL(/\/arama\?q=defter/);
  await expect(page.getByRole("heading", { name: /defter.*sonuçlar/i })).toBeVisible();
  await expect(page.getByRole("link", { name: "Daily Grid Spiralli Defter", exact: true })).toBeVisible();

  await page.goto("/arama?q=defter&category=kirtasiye&minPrice=0&maxPrice=500&sort=price-asc");
  await expect(page.getByRole("combobox", { name: "Kategori", exact: true })).toHaveValue("kirtasiye");
  await expect(page.getByLabel("Min. fiyat")).toHaveValue("0");
  await expect(page.getByLabel("Maks. fiyat")).toHaveValue("500");
  await expect(page.getByRole("combobox", { name: "Sıralama" })).toHaveValue("price-asc");
  await expect(page.getByText("Daily Grid Spiralli Defter")).toBeVisible();
  await page.screenshot({ path: "test-results/n08-search-filters-1440.png", fullPage: true });
});


test("category price filters and sorting change visible results", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/kategori/kirtasiye");

  const cards = page.locator(".catalog-grid > *");
  await expect(cards).toHaveCount(2);

  await page.getByRole("combobox", { name: "Ürün sıralaması" }).selectOption("price-desc");
  await expect(cards.first()).toContainText("Daily Grid Spiralli Defter");

  await page.getByRole("combobox", { name: "Ürün sıralaması" }).selectOption("price-asc");
  await expect(cards.first()).toContainText("Soft Tip 6'lı Marker Seti");

  await page.getByRole("button", { name: "Filtrele" }).click();
  const dialog = page.getByRole("dialog", { name: "Filtreler" });
  await dialog.getByLabel("1.000 TL ve üzeri").check();
  await dialog.getByRole("button", { name: "Sonuçları göster" }).click();
  await expect(page.getByRole("heading", { name: /aramana uygun ürün bulunamadı/i })).toBeVisible();

  await page.getByRole("button", { name: "Filtreleri temizle" }).click();
  await expect(page.locator(".catalog-grid > *")).toHaveCount(2);
});


test("mobile header keeps account and cart actions visible", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/");

  const account = page.getByRole("link", { name: "Hesabım" });
  const cart = page.getByRole("link", { name: /Sepetim/ });

  await expect(account).toBeVisible();
  await expect(cart).toBeVisible();

  const accountBox = await account.boundingBox();
  const cartBox = await cart.boundingBox();
  expect(accountBox).not.toBeNull();
  expect(cartBox).not.toBeNull();
  expect(accountBox!.x).toBeLessThan(cartBox!.x);

  await account.click();
  await expect(page).toHaveURL(/\/hesabim/);
});
