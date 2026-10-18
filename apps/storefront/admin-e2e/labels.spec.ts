import { readFile } from "node:fs/promises";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation (QR / barcode drawing included).
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const SKUS = {
  ean: { skuId: 11, productId: 1, productName: "Boyama Kalemi 12'li Ahşap Kutulu Set", skuCode: "KLM-001", barcode: "4006381333931", symbology: "EAN13", publicPrice: 129.9, currency: "TRY", active: true, published: true },
  zero: { skuId: 12, productId: 1, productName: "Sıfırlı barkod", skuCode: "000123", barcode: "0012345678905", symbology: "EAN13", publicPrice: 10, currency: "TRY", active: true, published: true },
  bad: { skuId: 13, productId: 2, productName: "Hatalı EAN", skuCode: "KLM-BAD", barcode: "4006381333932", symbology: "EAN13", publicPrice: 5, currency: "TRY", active: true, published: true },
  code: { skuId: 14, productId: 3, productName: "Kod 128 ürün", skuCode: "kod-1", barcode: "abc-0123", symbology: "CODE128", publicPrice: null, currency: "TRY", active: true, published: true },
  red: { skuId: 21, productId: 7, productName: "Pamuklu Tişört Uzun Kollu Basic", skuCode: "TSH-RED-M", barcode: "8690000000029", symbology: "EAN13", publicPrice: 100, currency: "TRY", active: true, published: true, variantLabel: "Renk: Kırmızı, Beden: M", saleUnit: "ADET", packageQuantity: 1 },
  blue: { skuId: 22, productId: 7, productName: "Pamuklu Tişört Uzun Kollu Basic", skuCode: "TSH-BLU-L", barcode: "8690000000036", symbology: "EAN13", publicPrice: 100, currency: "TRY", active: false, published: true, variantLabel: "Renk: Mavi, Beden: L", saleUnit: "ADET", packageQuantity: 1 },
  box: { skuId: 23, productId: 7, productName: "Pamuklu Tişört Uzun Kollu Basic", skuCode: "TSH-BOX-12", barcode: "8690000000043", symbology: "EAN13", publicPrice: 1100, currency: "TRY", active: true, published: true, variantLabel: null, saleUnit: "KUTU", packageQuantity: 12 },
  none: { skuId: 15, productId: 4, productName: "Barkodsuz", skuCode: "NOBAR", barcode: null, symbology: null, publicPrice: 1, currency: "TRY", active: true, published: true },
};

async function mockLabels(page: Page, roles: string[] = ["ADMIN"]) {
  const state = { requests: [] as string[], dataQueries: [] as URL[], productFailure: false };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const url = new URL(route.request().url());
    const key = url.pathname.slice("/api/admin/".length);
    state.requests.push(key);
    if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "etiket@example.test", roles } });
    if (key === "labels/skus") {
      const q = (url.searchParams.get("q") ?? "").toLowerCase();
      return route.fulfill({ json: Object.values(SKUS).filter((item) => `${item.skuCode} ${item.productName} ${item.barcode ?? ""}`.toLowerCase().includes(q)) });
    }
    if (key === "labels/data") {
      state.dataQueries.push(url);
      const ids = url.searchParams.getAll("ids").flatMap((value) => value.split(","));
      const codes = url.searchParams.getAll("codes");
      const productIds = url.searchParams.getAll("productIds").flatMap((value) => value.split(","));
      if (productIds.length > 0 && state.productFailure) return route.fulfill({ status: 400, json: { error: "En fazla 200 SKU istenebilir." } });
      const items = Object.values(SKUS).filter((item) => ids.includes(String(item.skuId)) || codes.includes(item.skuCode) || productIds.includes(String(item.productId)));
      const known = new Set(items.flatMap((item) => [String(item.skuId), item.skuCode, String(item.productId)]));
      return route.fulfill({ json: { items, unknown: [...ids, ...codes, ...productIds].filter((ref) => !known.has(ref)).map((ref) => (productIds.includes(ref) && !ids.includes(ref) ? `ürün ${ref}` : ref)) } });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

async function addSku(page: Page, query: string, skuCode: string) {
  await page.getByLabel("SKU ara").fill(query);
  await page.getByRole("button", { name: `Etikete ekle: ${skuCode}`, exact: true }).click();
}

for (const width of [320, 1440]) {
  test(`A4 and thermal label preview, invalid EAN refusal and print/PDF at ${width}px`, async ({ page }) => {
    test.setTimeout(90_000);
    const state = await mockLabels(page);
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/etiketler");
    await expect(page.getByRole("heading", { name: "Barkod etiketleri", level: 1 })).toBeVisible();
    await expect(page.getByText("Henüz SKU seçilmedi.")).toBeVisible();
    await expect(page.getByRole("button", { name: "Etiketleri yazdır" })).toBeDisabled();

    await addSku(page, "KLM-001", "KLM-001");
    await addSku(page, "000123", "000123");
    await addSku(page, "kod-1", "kod-1");
    await page.getByLabel("Adet: KLM-001").fill("30");
    await expect(page.getByTestId("label-count")).toHaveText("32 etiket · 2 sayfa");
    await expect(page.locator(".label-preview .lbl-bar")).toHaveCount(32);
    await expect(page.locator(".label-preview .lbl-bar").first()).toHaveAttribute("data-symbology", "EAN13");
    await expect(page.locator(".label-preview")).toContainText("0012345678905");
    await expect(page.getByTestId("label-geometry")).toContainText("65 × 35 mm");
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/labels-a4-${width}.png`, fullPage: true });

    // Invalid check digit: refused, explained, nothing is printed or downloaded, and the code is not "fixed".
    await addSku(page, "KLM-BAD", "KLM-BAD");
    await expect(page.getByRole("alert").filter({ hasText: "kontrol hanesi hatalı (girilen 2, beklenen 1)" })).toBeVisible();
    await expect(page.getByTestId("label-blocked")).toBeVisible();
    await expect(page.getByRole("button", { name: "Etiketleri yazdır" })).toBeDisabled();
    await expect(page.getByRole("button", { name: "PDF indir" })).toBeDisabled();
    await expect(page.locator(".label-preview")).toHaveCount(0);
    await expect(page.getByRole("cell", { name: "4006381333932", exact: true })).toBeVisible();
    // An explicit human choice of Code 128 makes the same value printable.
    await page.getByLabel("Kodlama: KLM-BAD").selectOption("CODE128");
    await expect(page.getByTestId("label-blocked")).toHaveCount(0);
    await expect(page.getByRole("button", { name: "Etiketleri yazdır" })).toBeEnabled();
    await page.getByRole("button", { name: "Listeden çıkar: KLM-BAD" }).click();

    // Thermal roll: one label per page at the exact roll size.
    await page.getByLabel("Şablon").selectOption("roll-50x30");
    await page.getByLabel("Yazıcı çözünürlüğü").selectOption("203");
    await page.getByLabel("Adet: KLM-001").fill("2");
    await expect(page.getByTestId("label-geometry")).toContainText("50 × 30 mm");
    await expect(page.getByTestId("label-count")).toHaveText("4 etiket · 4 sayfa");
    // 50 mm = 188.98 CSS px (browsers round computed lengths to 1/64 px).
    await expect.poll(() => page.locator(".label-preview .lbl-page").first().evaluate((node) => node.getBoundingClientRect().width / Number(getComputedStyle(node.parentElement!).transform.match(/matrix\(([^,]+)/)?.[1] ?? 1)), { timeout: 5000 }).toBeCloseTo((50 * 96) / 25.4, 0);
    await expect(page.locator(".label-preview .lbl-bar").first()).toHaveAttribute("data-module-dots", "3");
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/labels-thermal-${width}.png`, fullPage: true });

    // Printing builds a hidden iframe whose document carries the exact @page size.
    await page.getByRole("button", { name: "Etiketleri yazdır" }).click();
    const frame = page.locator("iframe[data-label-print]");
    await expect(frame).toBeAttached();
    const srcdoc = await frame.getAttribute("srcdoc");
    expect(srcdoc).toContain("@page{size:50mm 30mm;margin:0}");
    expect(srcdoc).toContain("0012345678905");
    expect((srcdoc!.match(/class="lbl-page"/g) ?? []).length).toBe(4);

    // PDF: right page count and size (50 x 30 mm = 141.73 x 85.04 pt).
    const download = page.waitForEvent("download");
    await page.getByRole("button", { name: "PDF indir" }).click();
    const file = await (await download).path();
    const pdf = (await readFile(file)).toString("latin1");
    expect(pdf.startsWith("%PDF")).toBe(true);
    expect((pdf.match(/\/Type\s*\/Page[^s]/g) ?? []).length).toBe(4);
    expect(pdf).toMatch(/\/MediaBox\s*\[\s*0\s+0\s+141\.7\d*\s+85\.0\d*\s*\]/);
    expect(errors).toEqual([]);
    expect(state.requests.filter((path) => path !== "auth/me" && !path.startsWith("labels/"))).toEqual([]);
  });
}

test("label settings are remembered per browser and survive unavailable storage", async ({ page }) => {
  await mockLabels(page);
  await page.goto("/etiketler");
  await page.getByLabel("Şablon").selectOption("roll-100x50");
  await page.getByLabel("Fiyat (KDV dahil)").check();
  await page.reload();
  await expect(page.getByLabel("Şablon")).toHaveValue("roll-100x50");
  await expect(page.getByLabel("Fiyat (KDV dahil)")).toBeChecked();
  await page.evaluate(() => window.localStorage.setItem("29harf.label-settings.v1", "{broken"));
  await page.reload();
  await expect(page.getByLabel("Şablon")).toHaveValue("a4-3x8");
});

test("price is shown in tr-TR format only when selected and comes from the server value", async ({ page }) => {
  await mockLabels(page);
  await page.goto("/etiketler");
  await addSku(page, "KLM-001", "KLM-001");
  await expect(page.locator(".label-preview")).not.toContainText("129,90 TL");
  await page.getByLabel("Fiyat (KDV dahil)").check();
  await expect(page.locator(".label-preview .lbl-info b").first()).toHaveText("129,90 TL");
});

test("entry links from the product and pick list load SKUs and report unknown ones", async ({ page }) => {
  const state = await mockLabels(page);
  await page.goto("/etiketler?ids=11,12&codes=kod-1&codes=YOK-1");
  await expect(page.getByRole("cell", { name: "KLM-001", exact: true })).toBeVisible();
  await expect(page.getByRole("cell", { name: "kod-1", exact: true })).toBeVisible();
  await expect(page.getByText("Bulunamayan SKU: YOK-1")).toBeVisible();
  expect(state.dataQueries).toHaveLength(1);
  expect(state.dataQueries[0].searchParams.getAll("codes")).toEqual(["kod-1", "YOK-1"]);
  await expect(page.getByTestId("label-count")).toHaveText("3 etiket · 1 sayfa");
});

test("SKU without barcode cannot be printed", async ({ page }) => {
  await mockLabels(page);
  await page.goto("/etiketler");
  await addSku(page, "NOBAR", "NOBAR");
  await expect(page.getByRole("alert").filter({ hasText: "Bu SKU'da barkod yok" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Etiketleri yazdır" })).toBeDisabled();
});

test("test sheet is available without any SKU and roles are enforced", async ({ page }) => {
  const state = await mockLabels(page, ["WAREHOUSE"]);
  await page.goto("/etiketler");
  await expect(page.getByRole("heading", { name: "Barkod etiketleri", level: 1 })).toBeVisible();
  await page.getByRole("button", { name: "Test sayfasını aç" }).click();
  const srcdoc = await page.locator("iframe[data-label-print]").getAttribute("srcdoc");
  expect(srcdoc).toContain("TEST-EAN13");
  expect(srcdoc).toContain("lbl-ruler");
  expect(state.requests).toEqual(["auth/me"]);

  const support = await page.context().newPage();
  const supportState = await mockLabels(support, ["SUPPORT"]);
  await support.goto("/etiketler");
  await expect(support.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(supportState.requests).toEqual(["auth/me"]);
});

for (const width of [320, 1440]) {
  test(`variant and pack text distinguishes sibling labels, "all variants" adds the whole product at ${width}px`, async ({ page }) => {
    const state = await mockLabels(page);
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/etiketler");
    await page.getByLabel("SKU ara").fill("TSH-RED");
    // The search result already tells siblings apart.
    await expect(page.locator(".label-results")).toContainText("Renk: Kırmızı, Beden: M");
    await page.getByRole("button", { name: "Ürünün tüm varyantlarını ekle: Pamuklu Tişört Uzun Kollu Basic" }).click();
    await expect(page.getByText("3 varyant listeye eklendi.")).toBeVisible();
    expect(state.dataQueries.at(-1)?.searchParams.getAll("productIds")).toEqual(["7"]);
    await expect(page.getByRole("cell", { name: "TSH-RED-M", exact: true })).toBeVisible();
    await expect(page.getByRole("row", { name: /TSH-BLU-L/ }).getByText("Pasif SKU")).toBeVisible();
    const variants = page.getByTestId("label-variant");
    await expect(variants).toHaveText(["Renk: Kırmızı, Beden: M", "Renk: Mavi, Beden: L", "12'li kutu"]);
    // Clicking it again never duplicates a SKU.
    await page.getByRole("button", { name: "Ürünün tüm varyantlarını ekle: Pamuklu Tişört Uzun Kollu Basic" }).click();
    await expect(page.getByTestId("label-count")).toHaveText("3 etiket · 1 sayfa");

    // Every printed label carries its own variant/pack line even though the product name is identical.
    const names = page.locator(".label-preview .lbl-name");
    await expect(names).toHaveCount(3);
    await expect(names.nth(0)).toContainText("Renk: Kırmızı, Beden: M");
    await expect(names.nth(1)).toContainText("Renk: Mavi, Beden: L");
    await expect(names.nth(2)).toContainText("12'li kutu");
    await expect(names.nth(2)).toContainText("Pamuklu");
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);

    // The print document and the thermal 50x30 label (one name line + variant line) keep the variant.
    await page.getByLabel("Şablon").selectOption("roll-50x30");
    await page.getByRole("button", { name: "Etiketleri yazdır" }).click();
    const srcdoc = await page.locator("iframe[data-label-print]").getAttribute("srcdoc");
    expect(srcdoc).toContain("12&#39;li kutu");
    expect(srcdoc).toContain("Renk: Kırmızı, Beden: M");
    await page.screenshot({ path: `test-results/labels-variants-${width}.png`, fullPage: true });

    // Switching the option off removes the text again; settings stay a per-browser convenience.
    await page.getByLabel("Varyant ve paket (renk, beden, 12'li kutu)").uncheck();
    await expect(page.locator(".label-preview")).not.toContainText("12'li kutu");
    await expect(page.locator(".label-preview")).not.toContainText("Kırmızı");
    await page.getByLabel("Varyant ve paket (renk, beden, 12'li kutu)").check();

    const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    const blocking = results.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
    expect(blocking.map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`)).toEqual([]);
  });
}

test("a product link loads all of its variants from the URL; unknown products and API errors are shown", async ({ page }) => {
  const state = await mockLabels(page);
  await page.goto("/etiketler?productIds=7&productIds=99");
  await expect(page.getByTestId("label-count")).toHaveText("3 etiket · 1 sayfa");
  await expect(page.getByText("Bulunamayan SKU: ürün 99")).toBeVisible();
  expect(state.dataQueries[0].searchParams.getAll("productIds")).toEqual(["7", "99"]);

  state.productFailure = true;
  await page.getByLabel("SKU ara").fill("KLM-001");
  await page.getByRole("button", { name: "Ürünün tüm varyantlarını ekle: Boyama Kalemi 12'li Ahşap Kutulu Set" }).click();
  await expect(page.getByText("En fazla 200 SKU istenebilir.")).toBeVisible();
  await expect(page.getByTestId("label-count")).toHaveText("3 etiket · 1 sayfa");
});
