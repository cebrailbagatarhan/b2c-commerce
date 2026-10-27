import { expect, test } from "@playwright/test";
import { readFileSync, writeFileSync } from "node:fs";
import { randomUUID } from "node:crypto";

const admin = "http://127.0.0.1:3001";
const local = "../../.local/";
const restarted = process.env.LOCAL_CHECK_PHASE === "restart";
const photo = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAFAAAAA8CAIAAAB+RarbAAAAY0lEQVR4nO3PAQ3AIADAMEAmchCGtrv4k71VsM197viT9XXA2wzXGa4zXGe4znCd4TrDdYbrDNcZrjNcZ7jOcJ3hOsN1husM1xmuM1xnuM5wneE6w3WG6wzXGa4zXGe4znDdA+6VAhLOxmiUAAAAAElFTkSuQmCC", "base64");

test("local Docker: staff login, uploaded photo, real catalog, customer and cart", async ({ page, context }) => {
  test.skip(restarted);
  const password = readFileSync(local + ".env", "utf8").match(/^HARF_LOCAL_ADMIN_PASSWORD=(.+)$/m)?.[1].trim();
  if (!password) throw new Error("Local launcher has not created credentials.");
  await page.goto(admin);
  await page.getByLabel("Personel e-posta").fill("yonetici@example.test");
  await page.getByLabel("Parola", { exact: true }).fill(password);
  await page.getByRole("button", { name: "Personel girişi" }).click();
  await expect(page.getByRole("heading", { name: "Günlük iş listesi" })).toBeVisible();
  await page.screenshot({ path: "test-results/local-admin.png", fullPage: true });

  const request = context.request;
  const csrf = await (await request.get(admin + "/api/csrf")).json();
  const headers = { "X-CSRF-Token": csrf.token };
  const slug = `yerel-${randomUUID()}`;
  const created = await request.post(admin + "/api/admin/catalog/products", { headers, data: {
    name: "Bilgisayar deneme ürünü", slug, description: "Yerel kalıcılık denemesi", brandName: "Örnek Marka",
    categorySlug: "kirtasiye", skuCode: slug, barcode: "0000000029", publicPrice: 123.45,
    stockQuantity: 5, vatRate: 20, published: true,
  } });
  expect(created.ok()).toBeTruthy();
  const product = await created.json();
  const uploaded = await request.post(`${admin}/api/admin/catalog/products/${product.id}/media`, {
    headers, multipart: { file: { name: "local.png", mimeType: "image/png", buffer: photo }, kind: "IMAGE", sortOrder: "0", altText: "Yerel ürün fotoğrafı" },
  });
  expect(uploaded.ok()).toBeTruthy();
  const media = await uploaded.json();
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto(`http://127.0.0.1:3000/urun/${slug}`);
  await expect(page.getByRole("heading", { name: "Bilgisayar deneme ürünü", exact: true })).toBeVisible();
  const img = page.locator(`img[src="/api/v1/catalog/media/${media.id}"]`).first();
  await expect.poll(() => img.evaluate((el: HTMLImageElement) => el.complete && el.naturalWidth > 0)).toBeTruthy();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  await page.screenshot({ path: "test-results/local-product-mobile.png", fullPage: true });
  await page.getByRole("button", { name: "Sepete ekle", exact: true }).first().click();
  await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();
  await page.goto("/sepet");
  await expect(page.getByText("Bilgisayar deneme ürünü").first()).toBeVisible();

  const email = `yerel-${randomUUID()}@example.test`;
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(`Local-${randomUUID()}`);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();
  await expect(page).toHaveURL(/\/hesabim\?new=1/);
  await expect(page.getByText(email)).toBeVisible();
  const customer = await request.get("http://127.0.0.1:3000/api/account/me");
  expect(customer.ok()).toBeTruthy();
  expect((await customer.json()).email).toBe(email);
  const staff = await request.get(admin + "/api/admin/auth/me");
  expect(staff.ok()).toBeTruthy();
  expect((await staff.json()).email).toBe("yonetici@example.test");
  await page.goto("/sepet");
  await expect(page.getByText("Bilgisayar deneme ürünü").first()).toBeVisible();
  await context.storageState({ path: local + "browser-state.json" });
  writeFileSync(local + "acceptance.json", JSON.stringify({ slug, mediaId: media.id, email }));
});

test("local Docker: recreated containers preserve product, image, account, cart and seed edits", async ({ browser, request }) => {
  test.skip(!restarted);
  const saved = JSON.parse(readFileSync(local + "acceptance.json", "utf8"));
  const context = await browser.newContext({ storageState: local + "browser-state.json" });
  const page = await context.newPage();
  await page.goto(`http://127.0.0.1:3000/urun/${saved.slug}`);
  await expect(page.getByRole("heading", { name: "Bilgisayar deneme ürünü", exact: true })).toBeVisible();
  const img = page.locator(`img[src="/api/v1/catalog/media/${saved.mediaId}"]`).first();
  await expect.poll(() => img.evaluate((el: HTMLImageElement) => el.complete && el.naturalWidth > 0)).toBeTruthy();
  await page.goto("http://127.0.0.1:3000/hesabim");
  await expect(page.getByText(saved.email)).toBeVisible();
  const staff = await context.request.get(admin + "/api/admin/auth/me");
  expect(staff.ok()).toBeTruthy();
  expect((await staff.json()).email).toBe("yonetici@example.test");
  await page.goto("http://127.0.0.1:3000/sepet");
  await expect(page.getByText("Bilgisayar deneme ürünü").first()).toBeVisible();
  await page.screenshot({ path: "test-results/local-restarted-cart.png", fullPage: true });
  const seed = await (await request.get("http://127.0.0.1:8081/api/v1/catalog/products/daily-grid-defter")).json();
  expect(seed.name).toBe("Yerel kalıcı değişiklik");
  expect(seed.variants[0].publicPrice).toBe(12.34);
  await context.close();
});
