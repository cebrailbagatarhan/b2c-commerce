import { expect, test, type Page } from "@playwright/test";

const first = { id: 1, version: 0, sourceKind: "ADMIN", variantKey: "red", options: "Renk: Kırmızı", skuCode: "FIRST-000", barcode: "0000129", unit: "AD", publicPrice: 10, stockQuantity: 5, vatRate: 20, active: true };
async function mock(page: Page, role = "ADMIN") {
  const state = { items: [{ ...first }, { ...first, id: 2, skuCode: "SECOND-000", barcode: "0000229", variantKey: "blue", options: "Renk: Mavi" }, { ...first, id: 3, skuCode: "ERP-000", sourceKind: "ERP" }],
    writes: [] as { id: number; body: Record<string, unknown> }[], queries: [] as URL[], conflict: false, fail: false };
  await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", route => {
    const request = route.request(), url = new URL(request.url()), key = url.pathname.slice(11);
    if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "variants@example.test", roles: [role] } });
    if (key === "catalog/products/1/variants") {
      state.queries.push(url);
      if (state.fail) return route.fulfill({ status: 503, json: { error: "Varyantlar şu anda yüklenemiyor." } });
      const q = url.searchParams.get("q") ?? "", filter = url.searchParams.get("state"), pageNo = Number(url.searchParams.get("page"));
      const items = pageNo ? [{ ...first, id: 26, skuCode: "PAGE-26" }] : state.items.filter(item =>
        (!q || item.skuCode.includes(q) || item.barcode.includes(q)) && (filter !== "INACTIVE" || !item.active));
      return route.fulfill({ json: { product: { id: 1, name: "Renkli defter", sourceKind: "ADMIN" }, items, total: q || filter === "INACTIVE" ? items.length : 26, page: pageNo, size: 25 } });
    }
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
