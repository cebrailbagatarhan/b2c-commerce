import { expect, test, type Page } from "@playwright/test";

// Read-only public review. Never log in, register, submit payment, or modify catalog data.
const store = "https://storefront-production-136e.up.railway.app";
const admin = "https://admin-production-a6e1.up.railway.app";

async function capture(page: Page, name: string) {
  await page.screenshot({ path: `test-results/live-${name}.png`, fullPage: true });
  const layout = await page.evaluate(() => ({
    viewport: window.innerWidth,
    document: document.documentElement.scrollWidth,
    overflow: [...document.querySelectorAll("main *")].filter((element) => {
      const rect = element.getBoundingClientRect();
      return rect.width > 0 && (rect.right > window.innerWidth + 1 || rect.left < -1);
    }).slice(0, 8).map((element) => ({ tag: element.tagName, class: element.className })),
  }));
  console.log(name, JSON.stringify(layout));
  expect(layout.document, `${name}: horizontal overflow`).toBeLessThanOrEqual(layout.viewport + 1);
}

for (const width of [320, 390, 1440]) {
  test(`live public storefront and admin at ${width}px`, async ({ browser }) => {
    const context = await browser.newContext({ viewport: { width, height: 900 } });
    const page = await context.newPage();
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.goto(store);
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await capture(page, `home-${width}`);
    const product = page.locator('a[href^="/urun/"]').first();
    await expect(product).toBeVisible();
    await product.click();
    await expect(page.getByRole("heading", { level: 1 })).toBeVisible();
    await capture(page, `product-${width}`);
    // Live site may still run the pre-autocomplete header (searchbox) until the next release.
    const search = page.getByRole("combobox", { name: "Ürün, kategori veya marka ara" })
      .or(page.getByRole("searchbox", { name: "Ürün, kategori veya marka ara" }));
    await search.fill("defter");
    await search.press("Enter");
    await expect(page.getByRole("heading", { level: 1 })).toContainText("defter");
    await expect(page.locator('.search-results a[href^="/urun/"]').first()).toBeVisible();
    await capture(page, `search-${width}`);
    await page.getByRole("link", { name: "Hesabım", exact: true }).click();
    await expect(page.getByRole("button", { name: "Giriş yap", exact: true })).toBeVisible();
    await capture(page, `account-${width}`);
    await page.goto(admin);
    await expect(page.getByRole("button", { name: "Personel girişi" })).toBeVisible();
    await capture(page, `admin-login-${width}`);
    expect(errors).toEqual([]);
    await context.close();
  });
}
