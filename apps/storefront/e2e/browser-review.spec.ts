import { expect, test } from "@playwright/test";

for (const width of [320, 390, 1440]) {
  test(`product discovery and compact favorites at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await page.route("**/api/account/favorites", (route) => route.fulfill({ json: [] }));
    await page.goto("/");
    const favorite = page.locator(".h29-product-card__favorite").first();
    await expect(favorite).toHaveText("");
    await expect(favorite.locator("svg")).toBeVisible();
    const bounds = await favorite.evaluate((element) => ({ width: element.clientWidth, scroll: element.scrollWidth }));
    expect(bounds.scroll).toBeLessThanOrEqual(bounds.width);
    await page.getByRole("link", { name: "Tümünü gör" }).click();
    await expect(page).toHaveURL(/\/arama$/);
    await expect(page.getByRole("heading", { name: "Tüm ürünlerde ara" })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/review-search-${width}.png`, fullPage: true });
  });
}

test("favorite failure is visible and does not change selected state", async ({ page }) => {
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  await page.route("**/api/account/favorites", (route) => route.fulfill({ json: [] }));
  await page.route("**/api/account/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/account/favorites/*", (route) => route.fulfill({ status: 503, json: { error: "Temporarily unavailable" } }));
  await page.goto("/urun/daily-grid-defter");
  const favorite = page.locator(".product-buy__favorite");
  await favorite.click();
  await expect(page.locator(".favorite-error")).toHaveText("Favori güncellenemedi. Lütfen tekrar dene.");
  await expect(favorite).toHaveAttribute("aria-pressed", "false");
  await expect(favorite).toBeEnabled();
  expect(errors).toEqual([]);
});

test("changing account mode clears stale status and exposes selected control", async ({ page }) => {
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await expect(page.getByRole("button", { name: "Üye ol", exact: true })).toHaveAttribute("aria-pressed", "true");
  await expect(page.getByRole("button", { name: "Hesap oluştur" })).toBeVisible();
  await page.getByLabel("Parola", { exact: true }).fill("test-only-password");
  await page.getByRole("button", { name: "Giriş", exact: true }).click();
  await expect(page.getByLabel("Parola", { exact: true })).toHaveValue("");
});
