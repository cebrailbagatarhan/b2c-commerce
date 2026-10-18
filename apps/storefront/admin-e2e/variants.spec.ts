import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const first = { id: 1, version: 0, sourceKind: "ADMIN", variantKey: "red", options: "Renk: Kırmızı", skuCode: "FIRST-000", barcode: "0000129", unit: "AD", publicPrice: 10, stockQuantity: 5, vatRate: 20, active: true, saleUnit: "ADET", packageQuantity: 1 };
async function mock(page: Page, role = "ADMIN") {
  const state = { items: [{ ...first }, { ...first, id: 2, skuCode: "SECOND-000", barcode: "0000229", variantKey: "blue", options: "Renk: Mavi" }, { ...first, id: 3, skuCode: "ERP-000", sourceKind: "ERP" }],
    writes: [] as { id: number; body: Record<string, unknown> }[], queries: [] as URL[], conflict: false, fail: false, createConflict: false, barcodeConflict: false, creates: [] as Record<string, unknown>[] };
  await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", route => {
    const request = route.request(), url = new URL(request.url()), key = url.pathname.slice(11);
    if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "variants@example.test", roles: [role] } });
    if (key === "catalog/products/1/variants") {
      if (request.method() === "POST") {
        state.creates.push(request.postDataJSON());
        if (state.barcodeConflict) return route.fulfill({ status: 409, json: { error: "Bu barkod başka bir SKU'da farklı birim veya paket adediyle kayıtlı. Aynı barkod iki farklı paket içeriğini temsil edemez; barkodu veya paket bilgisini düzeltin." } });
        if (state.createConflict) return route.fulfill({ status: 409, json: { error: "Bu seçenek kombinasyonu zaten var." } });
        const value = { ...first, ...request.postDataJSON(), id: 4, options: "Renk: Yeşil" };
        state.items.push(value); return route.fulfill({ status: 201, json: value });
      }
      state.queries.push(url);
      if (state.fail) return route.fulfill({ status: 503, json: { error: "Varyantlar şu anda yüklenemiyor." } });
      const q = url.searchParams.get("q") ?? "", filter = url.searchParams.get("state"), pageNo = Number(url.searchParams.get("page"));
      const items = pageNo ? [{ ...first, id: 26, skuCode: "PAGE-26" }] : state.items.filter(item =>
        (!q || item.skuCode.includes(q) || item.barcode.includes(q)) && (filter !== "INACTIVE" || !item.active));
      return route.fulfill({ json: { product: { id: 1, name: "Renkli defter", sourceKind: "ADMIN" }, items, total: q || filter === "INACTIVE" ? items.length : 26, page: pageNo, size: 25 } });
    }
    if (key === "catalog/products/1/variants/options") return route.fulfill({ json: [{ id: 11, attributeId: 1, attributeCode: "renk", attributeName: "Renk", optionCode: "yesil", optionLabel: "Yeşil" }] });
    if (key.startsWith("catalog/products/1/variants/")) {
      const id = Number(key.split("/").at(-1)), item = state.items.find(value => value.id === id)!;
      if (request.method() === "PUT") {
        state.writes.push({ id, body: request.postDataJSON() });
        if (state.conflict) return route.fulfill({ status: 409, json: { error: "Varyant başka bir işlem tarafından değiştirildi. Güncel kaydı yükleyip yeniden düzenleyin." } });
        Object.assign(item, request.postDataJSON(), { version: item.version + 1 });
      }
      return route.fulfill({ json: item });
    }
    return route.fulfill({ status: 404 });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`variant search edit selected SKU and archive at ${width}px`, async ({ page }) => {
    const state = await mock(page);
    await page.setViewportSize({ width, height: 950 }); await page.goto("/urunler/1/varyantlar");
    await page.getByLabel("SKU, barkod veya varyant ara").fill("0000229");
    await page.getByRole("button", { name: "Varyantları ara", exact: true }).click();
    await expect(page.getByText("1 varyant · Sayfa 1 / 1")).toBeVisible();
    await page.getByRole("button", { name: "SECOND-000 varyantını aç" }).click();
    await expect(page.getByLabel("Varyant barkodu", { exact: true })).toHaveValue("0000229");
    await page.getByLabel("Varyant SKU", { exact: true }).fill("0000099");
    await page.getByLabel("Varyant satış fiyatı").fill("23.50");
    await page.getByLabel("Varyant stok miktarı").fill("2.125");
    await page.getByLabel("Varyant aktif", { exact: true }).uncheck();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/variants-editor-${width}.png`, fullPage: true });
    await page.getByRole("button", { name: "Varyantı kaydet", exact: true }).click();
    await expect(page.locator(".variant-workspace > .admin-alert")).toContainText("Varyant pasife alındı");
    expect(state.writes).toHaveLength(1); expect(state.writes[0].id).toBe(2);
    expect(state.writes[0].body).toMatchObject({ version: 0, skuCode: "0000099", barcode: "0000229", publicPrice: 23.5, stockQuantity: 2.125, active: false });
    expect(state.items[0]).toEqual(first);
    await page.getByRole("button", { name: "Düzenleyiciyi kapat" }).click();
    await page.getByLabel("SKU, barkod veya varyant ara").fill("");
    await page.getByRole("button", { name: "Varyantları ara", exact: true }).click();
    await page.getByRole("button", { name: "Sonraki varyant sayfası" }).click();
    await expect(page.getByText("26 varyant · Sayfa 2 / 2")).toBeVisible();
    await expect(page.getByRole("button", { name: "PAGE-26 varyantını aç" })).toBeVisible();
  });

  test(`variant conflict keeps edits and ERP remains read only at ${width}px`, async ({ page }) => {
    const state = await mock(page);
    await page.setViewportSize({ width, height: 950 }); await page.goto("/urunler/1/varyantlar");
    await page.getByRole("button", { name: "ERP-000 varyantını aç" }).click();
    await expect(page.getByLabel("Varyant SKU", { exact: true })).toBeDisabled();
    await expect(page.getByRole("button", { name: "Varyantı kaydet", exact: true })).toBeDisabled();
    await page.getByRole("button", { name: "Düzenleyiciyi kapat" }).click();
    await page.getByRole("button", { name: "FIRST-000 varyantını aç" }).click();
    await page.getByLabel("Varyant barkodu", { exact: true }).fill("000000888");
    state.conflict = true;
    await page.getByRole("button", { name: "Varyantı kaydet", exact: true }).click();
    await expect(page.locator(".variant-workspace > .admin-alert")).toContainText("başka bir işlem");
    await expect(page.getByLabel("Varyant barkodu", { exact: true })).toHaveValue("000000888");
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/variants-conflict-${width}.png`, fullPage: true });
    state.items[0].version = 3; state.items[0].stockQuantity = 4; state.conflict = false;
    await page.getByRole("button", { name: "Düzenlemeyi bırak ve güncel kaydı yükle" }).click();
    await expect(page.getByLabel("Varyant stok miktarı")).toHaveValue("4");
    await page.getByLabel("Varyant barkodu", { exact: true }).fill("000000888");
    await page.getByRole("button", { name: "Varyantı kaydet", exact: true }).click();
    await expect(page.locator(".variant-workspace > .admin-alert")).toContainText("Varyant kaydedildi");
    expect(state.writes.at(-1)?.body.version).toBe(3);
  });
}

test("variant list errors recover and support cannot open the page", async ({ page }) => {
  const state = await mock(page); state.fail = true;
  await page.goto("/urunler/1/varyantlar");
  await expect(page.locator(".variant-workspace").getByRole("alert")).toContainText("şu anda yüklenemiyor");
  await expect(page.locator(".variant-list article")).toHaveCount(0);
  state.fail = false; await page.getByRole("button", { name: "Varyantları tekrar yükle" }).click();
  await expect(page.locator(".variant-list article")).toHaveCount(3);
});

test("support role cannot fetch variant data through the page", async ({ page }) => {
  const state = await mock(page, "SUPPORT"); await page.goto("/urunler/1/varyantlar");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  await expect(page.locator(".variant-list article")).toHaveCount(0);
  await expect(page.getByRole("heading", { name: "Varyantlar", exact: true })).toHaveCount(0);
  expect(state.queries).toHaveLength(0);
});

for (const width of [320, 1440]) test(`create option variant preserves failed form at ${width}px`, async ({ page }) => {
  const state = await mock(page); await page.setViewportSize({ width, height: 950 });
  await page.goto("/urunler/1/varyantlar"); await page.getByRole("button", { name: "Yeni varyant oluştur", exact: true }).click();
  await page.getByRole("button", { name: "Seçenekleri bul" }).click();
  await page.getByRole("button", { name: "Renk: Yeşil", exact: true }).click();
  await page.getByLabel("Yeni varyant SKU", { exact: true }).fill("000NEW");
  await page.getByLabel("Yeni varyant barkodu", { exact: true }).fill("000987");
  state.createConflict = true; await page.getByRole("button", { name: "Varyantı oluştur", exact: true }).click();
  await expect(page.locator(".variant-creator").getByRole("alert")).toContainText("zaten var");
  await expect(page.getByLabel("Yeni varyant barkodu", { exact: true })).toHaveValue("000987");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  await page.screenshot({ path: `test-results/variant-create-${width}.png`, fullPage: true });
  state.createConflict = false; await page.getByRole("button", { name: "Varyantı oluştur", exact: true }).click();
  await expect(page.locator(".variant-creator").getByRole("status")).toContainText("oluşturuldu");
  expect(state.items.at(-1)).toMatchObject({ skuCode: "000NEW", barcode: "000987", active: false, publicPrice: null });
});

for (const width of [320, 1440]) test(`package unit is edited, shown as 12'li kutu and barcode conflict keeps the form at ${width}px`, async ({ page }) => {
  const state = await mock(page); await page.setViewportSize({ width, height: 950 });
  await page.goto("/urunler/1/varyantlar");
  await page.getByRole("button", { name: "SECOND-000 varyantını aç" }).click();
  await expect(page.getByLabel("Paket adedi")).toBeDisabled();
  await page.getByLabel("Satış birimi").selectOption("KUTU");
  await expect(page.getByLabel("Paket adedi")).toBeEnabled();
  await page.getByLabel("Paket adedi").fill("12");
  await page.getByRole("button", { name: "Varyantı kaydet", exact: true }).click();
  await expect(page.locator(".variant-workspace > .admin-alert")).toContainText("Varyant kaydedildi");
  expect(state.writes.at(-1)?.body).toMatchObject({ saleUnit: "KUTU", packageQuantity: 12, version: 0 });
  await expect(page.locator("#variant-editor-title + p")).toContainText("12'li kutu");
  await expect(page.locator(".variant-list article").nth(1)).toContainText("Birim: 12'li kutu");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  await page.screenshot({ path: `test-results/variants-package-${width}.png`, fullPage: true });

  await page.getByRole("button", { name: "Yeni varyant oluştur", exact: true }).click();
  await page.getByRole("button", { name: "Seçenekleri bul" }).click();
  await page.getByRole("button", { name: "Renk: Yeşil", exact: true }).click();
  await page.getByLabel("Yeni varyant SKU", { exact: true }).fill("000BOX");
  await page.getByLabel("Yeni varyant barkodu", { exact: true }).fill("0000129");
  await page.getByLabel("Yeni varyant satış birimi").selectOption("PAKET");
  await page.getByLabel("Yeni varyant paket adedi").fill("6");
  state.barcodeConflict = true; await page.getByRole("button", { name: "Varyantı oluştur", exact: true }).click();
  await expect(page.locator(".variant-creator").getByRole("alert")).toContainText("farklı paket içeriğini");
  await expect(page.getByLabel("Yeni varyant paket adedi")).toHaveValue("6");
  expect(state.creates.at(-1)).toMatchObject({ saleUnit: "PAKET", packageQuantity: 6, optionIds: [11] });
  state.barcodeConflict = false; await page.getByLabel("Yeni varyant barkodu", { exact: true }).fill("0000555");
  await page.getByRole("button", { name: "Varyantı oluştur", exact: true }).click();
  await expect(page.locator(".variant-creator").getByRole("status")).toContainText("oluşturuldu");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
});

test("the variants page links to barcode labels for every variant of the product", async ({ page }) => {
  await mock(page);
  await page.goto("/urunler/1/varyantlar");
  const link = page.getByRole("link", { name: "Tüm varyantlar için barkod etiketi" });
  await expect(link).toBeVisible();
  await expect(link).toHaveAttribute("href", "/etiketler?productIds=1");
});
