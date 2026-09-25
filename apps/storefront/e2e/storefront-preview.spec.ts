import { expect, test } from "@playwright/test";

test("desktop storefront home to category to product", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 1000 });
  await page.goto("/");
  await expect(page.getByRole("heading", { name: /aradığın ürüne daha hızlı ulaş/i })).toBeVisible();
  await expect(page.getByText("Test mağazası").first()).toBeVisible();
  await page.screenshot({ path: "test-results/storefront-home-1440.png", fullPage: true });

  await page.getByRole("link", { name: /kırtasiye/i }).first().click();
  await expect(page.getByRole("heading", { name: "Kırtasiye" })).toBeVisible();
  await page.getByRole("link", { name: /daily grid spiralli defter ürününü incele/i }).click();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter" })).toBeVisible();
  await expect(page.getByText(/gerçek stok ve teslimat verisi/i)).toBeVisible();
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
  await expect(page.locator(".mobile-buybar")).toBeVisible();
  await page.locator(".mobile-buybar").getByRole("button", { name: "Sepete ekle" }).click();
  await expect(page.locator(".mobile-buybar").getByRole("button", { name: "Eklendi" })).toBeVisible();
  await page.goto("/sepet");
  await expect(page.getByRole("heading", { name: "Sepetim" })).toBeVisible();
  await expect(page.getByText("Daily Grid Spiralli Defter")).toBeVisible();
  await page.getByRole("button", { name: /daily grid spiralli defter adedini artır/i }).click();
  await page.reload();
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");
  await expect(page.getByText(/2 ×/)).toBeVisible();
  await page.screenshot({ path: "test-results/storefront-cart-390.png", fullPage: true });
});

test("category controlled error state", async ({ page }) => {
  await page.goto("/kategori/kirtasiye?state=error");
  await expect(page.getByRole("heading", { name: /kategori şu anda görüntülenemiyor/i })).toBeVisible();
});


test("global search keeps filters in URL", async ({ page }) => {
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/");
  const search = page.getByRole("searchbox", { name: /ürün, kategori veya marka ara/i });
  await search.fill("defter");
  await search.press("Enter");

  await expect(page).toHaveURL(/\/arama\?q=defter/);
  await expect(page.getByRole("heading", { name: /defter.*sonuçlar/i })).toBeVisible();
  await expect(page.getByText("Daily Grid Spiralli Defter")).toBeVisible();

  await page.goto("/arama?q=defter&category=kirtasiye&minPrice=0&maxPrice=500&sort=price-asc");
  await expect(page.getByRole("combobox", { name: "Kategori" })).toHaveValue("kirtasiye");
  await expect(page.getByLabel("Min. fiyat")).toHaveValue("0");
  await expect(page.getByLabel("Maks. fiyat")).toHaveValue("500");
  await expect(page.getByRole("combobox", { name: "Sıralama" })).toHaveValue("price-asc");
  await expect(page.getByText("Daily Grid Spiralli Defter")).toBeVisible();
  await page.screenshot({ path: "test-results/n08-search-filters-1440.png", fullPage: true });
});
