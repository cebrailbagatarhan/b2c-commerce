import { expect, test } from "@playwright/test";

test("DB to API to storefront catalog integration", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in N07 API integration job.");

  await page.setViewportSize({ width: 1280, height: 900 });
  await page.goto("/");
  await expect(page.getByText("Backend test kataloğu")).toBeVisible();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 3 }).first()).toBeVisible();
  await expect(page.getByRole("heading", { name: "Compact TR Klavye", level: 3 }).first()).toBeVisible();
  await expect(page.getByText("Yayın Dışı N07 Ürün")).toHaveCount(0);

  await page.goto("/kategori/kirtasiye");
  await expect(page.getByRole("heading", { name: "Kırtasiye" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 3 }).first()).toBeVisible();
  await expect(page.getByText("Yayın Dışı N07 Ürün")).toHaveCount(0);

  await page.getByRole("link", { name: /daily grid spiralli defter ürününü incele/i }).first().click();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter" })).toBeVisible();
  await expect(page.getByText("PostgreSQL catalog projection", { exact: true })).toBeVisible();
  await expect(page.locator("body")).not.toContainText("fiyat1");
  await expect(page.locator("body")).not.toContainText("b2b_price");

  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await page.goto("/sepet");
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 2 })).toBeVisible();

  await page.screenshot({ path: "test-results/n07-db-api-storefront.png", fullPage: true });

  await page.goto("/arama?q=Daily&category=kirtasiye&maxPrice=500&sort=relevance");
  await expect(page.getByText(/Kaynak: SQL fallback/i)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 3 })).toBeVisible();
  await expect(page.getByText("Yayın Dışı N07 Ürün")).toHaveCount(0);
  await expect(page.locator("body")).not.toContainText("b2b_price");
  await page.screenshot({ path: "test-results/n08-search-sql-fallback.png", fullPage: true });
});
