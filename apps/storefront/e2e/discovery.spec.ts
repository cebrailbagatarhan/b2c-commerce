import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

for (const width of [320, 1440]) {
  test(`collections and product comparison at ${width}px`, async ({ page }) => {
    const errors: string[] = []; page.on("pageerror", error => errors.push(error.message));
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/firsatlar");
    await expect(page.getByRole("heading", { name: "Haftanın fırsatları", exact: true })).toBeVisible();
    await page.getByRole("link", { name: "Yakında · 7 gün" }).click();
    await page.getByRole("heading", { name: "Yakında: demo kırtasiye seçkisi" }).getByRole("link").click();
    await expect(page.getByText(/Kampanya henüz başlamadı/)).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.evaluate(() => window.scrollTo(0, 0));
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0);
    await page.screenshot({ path: `test-results/collections-upcoming-${width}.png`, fullPage: true });
    await page.goto("/firsatlar/haftanin-demo-firsatlari");
    await page.getByRole("button", { name: "Studio Kablosuz Kulaklık: karşılaştırmaya ekle", exact: true }).click();
    await page.getByRole("button", { name: "Compact TR Klavye: karşılaştırmaya ekle", exact: true }).click();
    await expect(page.getByRole("link", { name: "Karşılaştırma (2/4)" })).toBeVisible();
    await page.reload();
    await expect(page.getByRole("link", { name: "Karşılaştırma (2/4)" })).toBeVisible();
    await page.getByRole("link", { name: "Karşılaştırma (2/4)" }).click();
    await expect(page.getByRole("heading", { name: "Ürün karşılaştırma" })).toBeVisible();
    await expect(page.getByRole("row", { name: /Marka/ })).toBeVisible();
    await page.getByLabel("Yalnız farkları göster").check();
    await expect(page.getByRole("row", { name: /Marka/ })).toHaveCount(0);
    await expect(page.getByRole("row", { name: /Fiyat \(KDV dahil\)/ })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.evaluate(() => window.scrollTo(0, 0));
    await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0);
    await page.screenshot({ path: `test-results/comparison-${width}.png`, fullPage: true });
    await page.getByRole("button", { name: "Studio Kablosuz Kulaklık karşılaştırmadan çıkar", exact: true }).click();
    await expect(page.getByText("Karşılaştırmak için aynı kategoriden 2–4 farklı ürün seçin.")).toBeVisible();
    expect(errors).toEqual([]);
  });
}

test("comparison rejects different categories and malformed or unavailable shared lists", async ({ page }) => {
  await page.goto("/urun/studio-kablosuz-kulaklik");
  await page.getByRole("button", { name: "Studio Kablosuz Kulaklık: karşılaştırmaya ekle", exact: true }).click();
  await page.goto("/urun/moduler-masaustu-duzenleyici");
  await page.getByRole("button", { name: "Modüler Masaüstü Düzenleyici: karşılaştırmaya ekle", exact: true }).click();
  await expect(page.getByText("Aynı kategoriden ürün seçin veya mevcut listeyi temizleyin.")).toBeVisible();
  await page.getByRole("button", { name: "Listeyi temizle" }).click();
  await expect(page.getByRole("link", { name: "Karşılaştırma (0/4)" })).toBeVisible();
  await page.goto("/karsilastir?urun=studio-kablosuz-kulaklik&urun=missing");
  await expect(page.getByText(/Seçilen ürünlerden biri artık yayında değil/)).toBeVisible();
  await page.goto("/karsilastir?urun=a&urun=b&urun=c&urun=d&urun=e");
  await expect(page.getByText("Karşılaştırmak için aynı kategoriden 2–4 farklı ürün seçin.")).toBeVisible();
  await page.goto("/firsatlar/missing");
  await expect(page.getByRole("heading", { name: "Bu koleksiyon artık gösterilemiyor" })).toBeVisible();
});
