import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import path from "node:path";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const adminRequire = createRequire(path.resolve(__dirname, "../../admin/package.json"));
const product = { id: 1, sourceKind: "ADMIN", erpProductId: "ADMIN-1", name: "Kontrol ürünü", slug: "kontrol-urunu", description: "", active: true, publicationStatus: "DRAFT", publishedAt: null, brandName: "Örnek Marka", categorySlug: "ev", categoryName: "Ev", skuCode: "00129", barcode: "0000012345678", publicPrice: 29.90, stockQuantity: 0, vatRate: 20, imageCount: 0, videoCount: 0, updatedAt: "2026-09-28T10:00:00Z", skuCount: 2, qualityIssues: ["MISSING_IMAGE", "NO_STOCK"] };

async function mockCatalog(page: Page) {
  const state = { failSearch: false, failExport: false, queries: [] as URL[], patches: [] as Record<string, unknown>[] };
  await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", route => {
    const url = new URL(route.request().url());
    const key = url.pathname.slice("/api/admin/".length);
    if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "catalog@example.test", roles: ["ADMIN"] } });
    if (key === "catalog/categories") return route.fulfill({ json: [{ id: 1, slug: "ev", name: "Ev" }] });
    if (key === "catalog/sync") return route.fulfill({ json: { configured: false, note: "Test", recentRuns: [] } });
    if (key === "catalog/products/search") {
      state.queries.push(url);
      if (state.failSearch) return route.fulfill({ status: 503, json: { error: "Katalog geçici olarak yüklenemiyor." } });
      const number = Number(url.searchParams.get("page"));
      return route.fulfill({ json: { items: [{ ...product, id: number + 1, sourceKind: number ? "ERP" : "ADMIN", name: number ? "Netsis ürünü" : product.name }], total: 26, page: number, size: 25 } });
    }
    if (key === "catalog/products/export") {
      state.queries.push(url);
      return state.failExport ? route.fulfill({ status: 422, json: { error: "Dışa aktarma en fazla 5000 üründür. Filtreleri daraltın; eksik dosya üretilmedi." } }) : route.fulfill({ json: { items: [product, { ...product, id: 29, name: "=HYPERLINK(unsafe)", skuCode: "00999", barcode: "0000000000029" }], total: 2, page: 0, size: 5000 } });
    }
    if (key === "catalog/saved-filters") return route.fulfill({ json: [] });
    if (key.endsWith("/missing-attributes")) return route.fulfill({ json: [] });
    if (key.endsWith("/skus")) return route.fulfill({ json: { items: [
      { skuId: 1, productId: 1, skuCode: "00129", barcode: product.barcode, active: true, stockQuantity: 0, options: null },
      { skuId: 2, productId: 1, skuCode: "SECONDARY-001", barcode: "0000000000029", active: false, stockQuantity: 5, options: null },
    ], total: 2, page: 0, size: 25, nextAfter: null } });
    if (key.endsWith("/codes")) return route.fulfill({ json: [{ id: 1, skuCode: "00129", barcode: product.barcode, active: true, stockQuantity: 0 }, { id: 2, skuCode: "SECONDARY-001", barcode: "0000000000029", active: false, stockQuantity: 5 }] });
    if (key.endsWith("/media")) return route.fulfill({ json: [] });
    if (route.request().method() === "PATCH") { state.patches.push(route.request().postDataJSON()); return route.fulfill({ json: product }); }
    return route.fulfill({ status: 404 });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`catalog barcode filters, pagination and source protection at ${width}px`, async ({ page }) => {
    const state = await mockCatalog(page);
    const errors: string[] = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/urunler");
    await expect(page.getByRole("cell", { name: /Kontrol ürünü/ })).toBeVisible();
    await page.getByLabel("Ürün ara", { exact: true }).fill("0000012345678");
    await page.getByLabel("Ürün kontrolü").selectOption("MISSING_IMAGE");
    await page.getByLabel("Kategori filtresi").selectOption("ev");
    await page.getByRole("button", { name: "Filtreleri uygula" }).click();
    await expect.poll(() => state.queries.at(-1)?.searchParams.get("q")).toBe("0000012345678");
    expect(state.queries.at(-1)?.searchParams.get("quality")).toBe("MISSING_IMAGE");
    await page.getByRole("button", { name: "Düzenle", exact: true }).click();
    await expect(page.getByLabel("Barkod", { exact: true })).toHaveValue("0000012345678");
    await expect(page.getByLabel("SKU", { exact: true })).toHaveValue("00129");
    await page.getByText("Ürünün SKU ve barkodları (2)", { exact: true }).click();
    await expect(page.getByText("SECONDARY-001", { exact: true })).toBeVisible();
    await page.getByLabel("Barkod", { exact: true }).fill("0000000000029");
    await page.getByRole("button", { name: "Değişiklikleri kaydet" }).click();
    await expect.poll(() => state.patches.length).toBe(1);
    expect(state.patches[0].barcode).toBe("0000000000029");
    await page.getByRole("button", { name: "Sonraki sayfa", exact: true }).click();
    await expect(page.getByText("26 ürün · Sayfa 2 / 2")).toBeVisible();
    await page.getByRole("button", { name: "Düzenle", exact: true }).click();
    await expect(page.getByLabel("Barkod", { exact: true })).toBeDisabled();
    await expect(page.getByLabel("SKU", { exact: true })).toBeDisabled();
    await page.getByRole("button", { name: "Değişiklikleri kaydet" }).click();
    await expect.poll(() => state.patches.length).toBe(2);
    expect(state.patches[1]).not.toHaveProperty("barcode");
    expect(state.patches[1]).not.toHaveProperty("skuCode");
    await expect(page.getByRole("button", { name: "Sonraki sayfa", exact: true })).toBeDisabled();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/catalog-quality-${width}.png`, fullPage: true });
    expect(errors).toEqual([]);
  });
}

test("catalog export includes all filtered rows, preserves code text and refuses partial files", async ({ page }, testInfo) => {
  const state = await mockCatalog(page);
  await page.goto("/urunler");
  await expect(page.getByRole("button", { name: "Excel indir" })).toBeVisible();
  for (const format of ["xlsx", "csv"] as const) {
    const pending = page.waitForEvent("download");
    await page.getByRole("button", { name: format === "xlsx" ? "Excel indir" : "CSV indir" }).click();
    const download = await pending;
    const target = testInfo.outputPath(`catalog.${format}`);
    await download.saveAs(target);
    const bytes = await readFile(target);
    expect(download.suggestedFilename()).toMatch(new RegExp(`^29harf-katalog-.*\\.${format}$`));
    if (format === "xlsx") {
      const { Workbook } = adminRequire("exceljs");
      const workbook = new Workbook(); await workbook.xlsx.load(bytes);
      const sheet = workbook.getWorksheet("Rapor");
      expect(sheet.getCell("E6").value).toBe("00129");
      expect(sheet.getCell("F6").value).toBe("0000012345678");
      expect(sheet.getCell("B7").value).toBe("=HYPERLINK(unsafe)");
      expect(sheet.getCell("E7").value).toBe("00999");
      expect(sheet.getCell("H6").value).toBe(29.9);
    } else {
      const text = bytes.toString("utf8");
      expect(text).toContain('"0000012345678"'); expect(text).toContain("'=HYPERLINK(unsafe)");
      expect(text).toContain('"00999"');
    }
  }
  expect(state.queries.some(url => url.pathname.endsWith("/export"))).toBe(true);
  state.failExport = true;
  let downloads = 0; page.on("download", () => downloads++);
  await page.getByRole("button", { name: "Excel indir" }).click();
  await expect(page.locator(".catalog-export [role=alert]")).toContainText("en fazla 5000");
  expect(downloads).toBe(0);
  state.failExport = false;
  const retried = page.waitForEvent("download");
  await page.getByRole("button", { name: "Excel indir" }).click(); await retried;
});

test("catalog search failure can recover without stale rows", async ({ page }) => {
  const state = await mockCatalog(page); state.failSearch = true;
  await page.goto("/urunler");
  await expect(page.locator("#catalog-management > [role=alert]")).toContainText("Katalog geçici olarak yüklenemiyor.");
  await expect(page.getByRole("cell", { name: /Kontrol ürünü/ })).toHaveCount(0);
  state.failSearch = false;
  await page.getByRole("button", { name: "Ürünleri tekrar yükle" }).click();
  await expect(page.getByRole("cell", { name: /Kontrol ürünü/ })).toBeVisible();
});
