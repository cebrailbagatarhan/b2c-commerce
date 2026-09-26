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
  await expect(page.getByText("Ürün kalıcı sepete eklendi.")).toBeVisible();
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


test("customer account address favorite and logout integration", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");

  const email = "browser-n09@example.test";
  const password = "BrowserPass-123";

  await page.goto("/hesap/giris");
  await expect(page.getByRole("heading", { name: /Adreslerini ve favorilerini/i })).toBeVisible();
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();

  await expect(page).toHaveURL(/\/hesabim\?new=1/);
  await expect(page.getByText(email)).toBeVisible();

  await page.getByLabel("Ad soyad").fill("N09 Browser Kullanıcı");
  await page.getByLabel("Telefon").fill("+90 555 000 0909");
  await page.getByLabel("Adres", { exact: true }).fill("Test Mahallesi 29");
  await page.getByLabel("İlçe").fill("Konak");
  await page.getByLabel("Şehir").fill("İzmir");
  await page.getByLabel("Posta kodu").fill("35000");
  await page.getByRole("button", { name: "Adresi kaydet" }).click();
  await expect(page.getByText("N09 Browser Kullanıcı")).toBeVisible();
  await expect(page.getByText("Varsayılan teslimat", { exact: true })).toBeVisible();

  await page.goto("/urun/daily-grid-defter");
  const favorite = page.getByRole("button", { name: /Favorilere ekle|Favorilerde/ }).first();
  await favorite.click();
  await expect(page.getByRole("button", { name: /Favorilerden çıkar|Favorilerde/ }).first()).toBeVisible();

  await page.goto("/hesabim#favoriler");
  await expect(page.getByRole("link", { name: "Daily Grid Spiralli Defter" })).toBeVisible();

  await page.screenshot({ path: "test-results/n09-customer-account.png", fullPage: true });

  await page.getByRole("button", { name: "Çıkış yap" }).click();
  await expect(page).toHaveURL("/");
  await page.goto("/hesabim");
  await expect(page).toHaveURL(/\/hesap\/giris/);
});


test("server cart persists across reload and guest login merge is idempotent", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");

  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/urun/daily-grid-defter");
  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await expect(page.getByText("Ürün kalıcı sepete eklendi.")).toBeVisible();
  await page.goto("/sepet");
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 2 })).toBeVisible();
  await page.getByRole("button", { name: /daily grid spiralli defter adedini artır/i }).click();
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");

  await page.reload();
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");
  await expect(page.getByText(/2 ×/)).toBeVisible();

  const email = "browser-n11@example.test";
  const password = "BrowserCartPass-123";
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();

  await expect(page).toHaveURL(/\/hesabim\?new=1/);
  await page.goto("/sepet");
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");
  await expect(page.getByText(/2 ×/)).toBeVisible();

  await page.goto("/hesabim");
  await page.getByRole("button", { name: "Çıkış yap" }).click();
  await expect(page).toHaveURL("/");

  await page.goto("/hesap/giris");
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Giriş yap" }).click();
  await expect(page).toHaveURL("/hesabim");

  await page.goto("/sepet");
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");
  await expect(page.getByText(/2 ×/)).toBeVisible();
  await page.screenshot({ path: "test-results/n11-server-cart.png", fullPage: true });
});


test("checkout flow validates address delivery terms and keeps real payment closed", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");

  await page.setViewportSize({ width: 390, height: 844 });

  const email = "browser-n12@example.test";
  const password = "BrowserCheckoutPass-123";
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();
  await expect(page).toHaveURL(/\/hesabim\?new=1/);

  await page.getByLabel("Ad soyad").fill("N12 Browser Kullanıcı");
  await page.getByLabel("Telefon").fill("+90 555 000 1212");
  await page.getByLabel("Adres", { exact: true }).fill("Checkout Mahallesi 12");
  await page.getByLabel("İlçe").fill("Konak");
  await page.getByLabel("Şehir").fill("İzmir");
  await page.getByLabel("Posta kodu").fill("35000");
  await page.getByRole("button", { name: "Adresi kaydet" }).click();
  await expect(page.getByText("N12 Browser Kullanıcı")).toBeVisible();

  await page.goto("/urun/daily-grid-defter");
  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await expect(page.getByText("Ürün kalıcı sepete eklendi.")).toBeVisible();

  await page.goto("/sepet");
  await page.getByRole("link", { name: "Checkout'a geç" }).click();
  await expect(page).toHaveURL("/odeme");
  await expect(page.getByRole("heading", { name: /Siparişini tamamlamadan önce/i })).toBeVisible();

  await page.getByRole("button", { name: "Teslimata devam et" }).click();
  await expect(page.getByRole("heading", { name: "Teslimat ve kupon" })).toBeVisible();

  await page.getByRole("button", { name: "Ödeme adımına geç" }).click();
  await expect(page.getByRole("heading", { name: "Ödeme öncesi son kontrol" })).toBeVisible();
  await expect(page.getByText("Teslim tarihi henüz sağlayıcıdan alınmıyor.")).toHaveCount(0);

  await page.getByRole("checkbox").check();
  await page.getByRole("button", { name: "Koşulları sunucuda onayla" }).click();
  await expect(page.getByText("Checkout doğrulaması tamamlandı.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Gerçek ödeme henüz kapalı" })).toBeDisabled();

  await page.screenshot({ path: "test-results/n12-checkout-mobile.png", fullPage: true });
});


test("server cart concurrent tabs bootstrap one CSRF token and preserve both additions", async ({ page, context }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");
  await page.goto("/urun/daily-grid-defter");
  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await expect(page.getByText("Ürün kalıcı sepete eklendi.")).toBeVisible();
  const other = await context.newPage();
  await other.goto("/urun/daily-grid-defter");
  await page.reload();
  await context.clearCookies({ name: "29harf_csrf" });
  let csrfRequests = 0;
  context.on("request", (request) => {
    if (new URL(request.url()).pathname === "/api/account/csrf") csrfRequests++;
  });
  await Promise.all([
    page.getByRole("button", { name: "Sepete ekle" }).first().click(),
    other.getByRole("button", { name: "Sepete ekle" }).first().click(),
  ]);
  await expect(page.getByText("Ürün kalıcı sepete eklendi.")).toBeVisible();
  await expect(other.getByText("Ürün kalıcı sepete eklendi.")).toBeVisible();
  expect(csrfRequests).toBe(1);
  await page.goto("/sepet");
  await expect(page.locator(".cart-heading > strong")).toHaveText("3 ürün");
  await other.close();
});
