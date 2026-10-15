import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

type SavedFilter = { id: number; name: string; shared: boolean; mine: boolean; ownerLabel: string | null; filters: Record<string, string>; version: number; updatedAt: string; editable: boolean };

function sku(n: number, overrides: Record<string, unknown> = {}) {
  return {
    skuId: n, productId: 7, productName: `Ürün ${n}`, productSlug: `urun-${n}`, productSource: "ERP", skuSource: "ERP",
    publicationStatus: "PUBLISHED", productActive: true, brandName: "Marka", categoryName: "Ev",
    skuCode: `000${n}`, barcode: n % 2 ? `00860000000${n}` : null, variantKey: "default", unit: "AD",
    publicPrice: 10 + n, vatRate: 20, stockQuantity: n % 3 ? 5 : 0, active: true, updatedAt: "2026-10-14T10:00:00Z", options: null,
    missingBarcode: n % 2 === 0, duplicateBarcode: false, noStock: n % 3 === 0, ...overrides,
  };
}

async function mockOps(page: Page, role = "ADMIN", initialSaved: SavedFilter[] = []) {
  const state = {
    skuQueries: [] as URL[], exportQueries: [] as URL[], failExport: false, asyncOnly: false,
    job: null as Record<string, unknown> | null, jobPolls: 0, jobDownloads: 0, jobRequests: [] as unknown[],
    saved: initialSaved, savedRequests: [] as { method: string; path: string; body: unknown }[],
    puts: [] as unknown[], rules: [{ categoryId: 1, categorySlug: "ev", categoryName: "Ev", attributes: [{ id: 5, code: "garanti", name: "Garanti süresi", dataType: "TEXT" }] }],
  };
  await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async route => {
    const request = route.request(), url = new URL(request.url()), key = url.pathname.slice("/api/admin/".length), method = request.method();
    if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "ops@example.test", roles: [role] } });
    if (key === "catalog/categories") return route.fulfill({ json: [{ id: 1, slug: "ev", name: "Ev" }, { id: 2, slug: "mutfak", name: "Mutfak" }] });
    if (key === "catalog/sync") return route.fulfill({ json: { configured: false, note: "Test", recentRuns: [] } });
    if (key === "catalog/skus") {
      state.skuQueries.push(url);
      const pageNo = Number(url.searchParams.get("page") ?? 0);
      const count = pageNo === 2 ? 20 : 50;
      return route.fulfill({ json: { items: Array.from({ length: count }, (_, i) => sku(pageNo * 50 + i + 1)), total: 120, page: pageNo, size: 50, nextAfter: null } });
    }
    if (key === "catalog/skus/export-jobs" && method === "GET") {
      state.jobPolls++;
      // Each poll moves a queued job forward: PENDING -> IN_PROGRESS 40% -> DONE.
      if (state.job && state.jobPolls >= 2) state.job = state.jobPolls === 2
        ? { ...state.job, status: "IN_PROGRESS", processedRows: 48000, progressPercent: 40 }
        : { ...state.job, status: "DONE", processedRows: 120000, progressPercent: 100, fileName: "29harf-sku-katalog-20261015-1030.xlsx", fileSize: 4_300_000, downloadable: true, expiresAt: "2026-10-16T10:30:00Z", finishedAt: "2026-10-15T10:31:00Z" };
      return route.fulfill({ json: state.job ? [state.job] : [] });
    }
    if (key === "catalog/skus/export-jobs" && method === "POST") {
      state.jobRequests.push(request.postDataJSON());
      state.jobPolls = 0;
      state.job = { id: "0b6b1d6e-1f0a-4f6e-9c1e-2f5b8b0c7d11", status: "PENDING", format: (request.postDataJSON() as { format: string }).format, totalRows: 120000, processedRows: 0, progressPercent: 0, fileName: null, fileSize: null, error: null, createdAt: "2026-10-15T10:30:00Z", finishedAt: null, expiresAt: null, downloadable: false, mine: true };
      return route.fulfill({ status: 202, json: state.job });
    }
    if (key.startsWith("catalog/skus/export-jobs/") && key.endsWith("/download")) {
      state.jobDownloads++;
      return route.fulfill({ status: 200, headers: { "content-type": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "content-disposition": 'attachment; filename="29harf-sku-katalog-20261015-1030.xlsx"' }, body: Buffer.from("PK-fake-xlsx") });
    }
    if (key === "catalog/skus/export") {
      state.exportQueries.push(url);
      if (state.asyncOnly) return route.fulfill({ status: 409, json: { error: "Bu dışa aktarma 120000 SKU içeriyor; doğrudan indirme en fazla 20000 SKU içindir. Arka planda hazırlanan dışa aktarmayı kullanın." } });
      if (state.failExport) return route.fulfill({ status: 422, json: { error: "Dışa aktarma en fazla 250000 SKU'dur (300001 eşleşme). Filtreleri daraltın; eksik dosya üretilmedi." } });
      const xlsx = url.searchParams.get("format") === "xlsx";
      return route.fulfill({
        status: 200,
        headers: { "content-type": xlsx ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" : "text/csv;charset=UTF-8", "content-disposition": `attachment; filename="29harf-sku-katalog-20261014-1030.${xlsx ? "xlsx" : "csv"}"` },
        body: xlsx ? Buffer.from("PK-fake-xlsx") : "﻿\"SKU\";\"Barkod\"\r\n\"0001\";\"0086000000001\"\r\n",
      });
    }
    if (key === "catalog/saved-filters" && method === "GET") return route.fulfill({ json: state.saved });
    if (key === "catalog/saved-filters" && method === "POST") {
      const body = request.postDataJSON() as { name: string; shared: boolean; filters: Record<string, string> };
      state.savedRequests.push({ method, path: key, body });
      const created: SavedFilter = { id: 100 + state.saved.length, name: body.name, shared: body.shared, mine: true, ownerLabel: "ops", filters: body.filters, version: 0, updatedAt: "2026-10-14T10:00:00Z", editable: true };
      state.saved = [...state.saved, created];
      return route.fulfill({ status: 201, json: created });
    }
    if (key.startsWith("catalog/saved-filters/") && method === "DELETE") {
      state.savedRequests.push({ method, path: key, body: null });
      state.saved = state.saved.filter(item => `catalog/saved-filters/${item.id}` !== key);
      return route.fulfill({ status: 204 });
    }
    if (key === "catalog/attributes") return route.fulfill({ json: [{ id: 5, code: "garanti", name: "Garanti süresi", dataType: "TEXT" }, { id: 6, code: "renk", name: "Renk", dataType: "OPTION" }] });
    if (key === "catalog/required-attributes") return route.fulfill({ json: state.rules });
    if (key.startsWith("catalog/categories/") && key.endsWith("/required-attributes") && method === "PUT") {
      state.puts.push({ key, body: request.postDataJSON() });
      return route.fulfill({ json: { categoryId: 2, categorySlug: "mutfak", categoryName: "Mutfak", attributes: [] } });
    }
    if (key === "catalog-health") return route.fulfill({ json: { computedAt: "2026-10-14T10:00:00Z", publishedProducts: 3, totalIssues: 0, rules: [] } });
    return route.fulfill({ status: 404 });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`SKU review pages through the whole catalog, filters and exports at ${width}px`, async ({ page }, testInfo) => {
    const state = await mockOps(page);
    const errors: string[] = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/urunler/kodlar");
    await expect(page.getByRole("heading", { name: "Kod incelemesi" })).toBeVisible();
    await expect(page.getByText("120 SKU · Sayfa 1 / 3")).toBeVisible();
    await expect(page.getByRole("button", { name: "Önceki sayfa" })).toBeDisabled();
    await page.getByRole("button", { name: "Sonraki sayfa" }).click();
    await expect(page.getByText("120 SKU · Sayfa 2 / 3")).toBeVisible();
    expect(state.skuQueries.at(-1)?.searchParams.get("page")).toBe("1");
    await page.getByRole("button", { name: "Sonraki sayfa" }).click();
    await expect(page.getByText("120 SKU · Sayfa 3 / 3")).toBeVisible();
    await expect(page.getByRole("button", { name: "Sonraki sayfa" })).toBeDisabled();
    await expect(page.getByRole("cell", { name: /^000120/ })).toBeVisible(); // row 120 exists: far beyond a 100/200 ceiling

    await page.getByLabel("Kod kontrolü").selectOption("MISSING_BARCODE");
    await page.getByLabel("SKU, barkod veya ürün ara").fill("0086");
    await page.getByRole("button", { name: "Filtreleri uygula" }).click();
    await expect.poll(() => state.skuQueries.at(-1)?.searchParams.get("quality")).toBe("MISSING_BARCODE");
    expect(state.skuQueries.at(-1)?.searchParams.get("page")).toBe("0");
    expect(state.skuQueries.at(-1)?.searchParams.get("q")).toBe("0086");

    for (const [format, button, extension] of [["xlsx", "Tüm SKU’ları Excel’e aktar", "xlsx"], ["csv", "Tüm SKU’ları CSV’ye aktar", "csv"]] as const) {
      const pending = page.waitForEvent("download");
      await page.getByRole("button", { name: button }).click();
      const download = await pending;
      expect(download.suggestedFilename()).toBe(`29harf-sku-katalog-20261014-1030.${extension}`);
      const target = testInfo.outputPath(`skus.${extension}`);
      await download.saveAs(target);
      const query = state.exportQueries.at(-1)!;
      expect(query.searchParams.get("format")).toBe(format);
      expect(query.searchParams.get("quality")).toBe("MISSING_BARCODE"); // the applied filter, not the page
      expect(query.searchParams.get("q")).toBe("0086");
      expect(query.searchParams.has("page")).toBe(false);
    }

    state.failExport = true;
    let downloads = 0; page.on("download", () => downloads++);
    await page.getByRole("button", { name: "Tüm SKU’ları Excel’e aktar" }).click();
    await expect(page.locator(".catalog-sku-export [role=alert]")).toContainText("Filtreleri daraltın");
    expect(downloads).toBe(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({ path: `test-results/catalog-sku-review-${width}.png`, fullPage: true });
    expect(errors).toEqual([]);
  });
}

for (const width of [320, 1440]) {
  test(`a large export becomes a background job with progress and a download at ${width}px`, async ({ page }, testInfo) => {
    const state = await mockOps(page);
    state.asyncOnly = true;
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/urunler/kodlar");
    await page.getByLabel("Kod kontrolü").selectOption("MISSING_BARCODE");
    await page.getByRole("button", { name: "Filtreleri uygula" }).click();
    await expect.poll(() => state.skuQueries.at(-1)?.searchParams.get("quality")).toBe("MISSING_BARCODE");

    let downloads = 0; page.on("download", () => downloads++);
    await page.getByRole("button", { name: "Tüm SKU’ları Excel’e aktar" }).click();
    // Refused for direct download (409) -> a job is queued with the applied filters, nothing is saved yet.
    const jobs = page.getByLabel("Arka plan dışa aktarmaları");
    await expect(jobs.getByText(/Excel · Sırada · 120\.000 SKU/)).toBeVisible();
    expect(state.jobRequests).toEqual([{ format: "xlsx", q: "", source: "ALL", publication: "ALL", category: "", quality: "MISSING_BARCODE" }]);
    expect(downloads).toBe(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);

    // Progress is shown while the worker runs, then the finished file can be downloaded.
    await expect(jobs.getByRole("progressbar")).toBeVisible({ timeout: 10_000 });
    await expect(jobs.getByText("%40")).toBeVisible();
    await page.screenshot({ path: `test-results/catalog-export-job-progress-${width}.png`, fullPage: true });
    const button = jobs.getByRole("button", { name: "Hazır dosyayı indir" });
    await expect(button).toBeVisible({ timeout: 10_000 });
    await expect(jobs.getByText(/Saklama süresi/)).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    const pending = page.waitForEvent("download");
    await button.click();
    const download = await pending;
    expect(download.suggestedFilename()).toBe("29harf-sku-katalog-20261015-1030.xlsx");
    await download.saveAs(testInfo.outputPath("job.xlsx"));
    expect(state.jobDownloads).toBe(1);
    await page.screenshot({ path: `test-results/catalog-export-job-done-${width}.png`, fullPage: true });
  });
}

test("saved filters: ADMIN saves, shares, applies and deletes; a shared filter is read-only for CONTENT", async ({ page }) => {
  const state = await mockOps(page, "ADMIN");
  await page.goto("/urunler/kodlar");
  await page.getByLabel("Kod kontrolü").selectOption("DUPLICATE_BARCODE");
  await page.getByLabel("Yayın filtresi").selectOption("PUBLISHED");
  await page.getByRole("button", { name: "Filtreleri uygula" }).click();
  await expect.poll(() => state.skuQueries.at(-1)?.searchParams.get("quality")).toBe("DUPLICATE_BARCODE");

  await page.getByRole("button", { name: "Mevcut filtreyi kaydet" }).click();
  await page.getByLabel("Filtre adı").fill("Tekrarlı barkodlar");
  await page.getByLabel("Tüm katalog personeliyle paylaş").check();
  await page.getByRole("button", { name: "Kaydet", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "kaydedildi" })).toBeVisible();
  expect(state.savedRequests[0].body).toEqual({ name: "Tekrarlı barkodlar", shared: true,
    filters: { q: "", source: "ALL", publication: "PUBLISHED", category: "", quality: "DUPLICATE_BARCODE" } });

  // Reset the list, then apply the saved filter again.
  await page.getByRole("button", { name: "Temizle" }).click();
  await expect.poll(() => state.skuQueries.at(-1)?.searchParams.get("quality")).toBe("ALL");
  await page.locator(".catalog-saved select").selectOption({ label: "Tekrarlı barkodlar · herkesle paylaşılıyor" });
  await page.getByRole("button", { name: "Filtreyi uygula" }).click();
  await expect.poll(() => state.skuQueries.at(-1)?.searchParams.get("quality")).toBe("DUPLICATE_BARCODE");
  await expect(page.getByLabel("Kod kontrolü")).toHaveValue("DUPLICATE_BARCODE");

  page.once("dialog", dialog => void dialog.accept());
  await page.getByRole("button", { name: "Sil", exact: true }).click();
  await expect(page.getByRole("status").filter({ hasText: "silindi" })).toBeVisible();
  expect(state.savedRequests.at(-1)).toMatchObject({ method: "DELETE", path: "catalog/saved-filters/100" });
});

test("saved filters: CONTENT cannot share and cannot change a shared filter", async ({ page }) => {
  const shared: SavedFilter = { id: 9, name: "Görseli eksik", shared: true, mine: false, ownerLabel: "Yönetici", filters: { quality: "MISSING_IMAGE" }, version: 2, updatedAt: "2026-10-14T10:00:00Z", editable: false };
  await mockOps(page, "CONTENT", [shared]);
  await page.goto("/urunler/kodlar");
  await page.locator(".catalog-saved select").selectOption({ label: "Görseli eksik · paylaşılan (Yönetici)" });
  await expect(page.getByRole("button", { name: "Sil", exact: true })).toBeDisabled();
  await expect(page.getByRole("button", { name: "Seçiliyi mevcut filtreyle güncelle" })).toBeDisabled();
  await expect(page.getByText("yalnız yönetici (ADMIN) değiştirebilir veya silebilir")).toBeVisible();
  await page.getByRole("button", { name: "Mevcut filtreyi kaydet" }).click();
  await expect(page.getByLabel("Tüm katalog personeliyle paylaş")).toHaveCount(0);
  await page.getByRole("button", { name: "Filtreyi uygula" }).click();
  await expect(page.getByLabel("Kod kontrolü")).toHaveValue("MISSING_IMAGE");
});

test("product edit screen lists every SKU page by page instead of the first 200", async ({ page }) => {
  const queries: URL[] = [];
  await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", route => {
    const url = new URL(route.request().url()), key = url.pathname.slice("/api/admin/".length);
    if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "ops@example.test", roles: ["ADMIN"] } });
    if (key === "catalog/categories") return route.fulfill({ json: [{ id: 1, slug: "ev", name: "Ev" }] });
    if (key === "catalog/sync") return route.fulfill({ json: { configured: false, note: "Test", recentRuns: [] } });
    if (key === "catalog/products/search") return route.fulfill({ json: { items: [{ id: 7, sourceKind: "ERP", erpProductId: "E7", name: "Çok varyantlı", slug: "cok-varyantli", description: "x", active: true, publicationStatus: "PUBLISHED", publishedAt: null, brandName: "M", categorySlug: "ev", categoryName: "Ev", skuCode: "A", barcode: "B", publicPrice: 1, stockQuantity: 1, vatRate: 20, imageCount: 1, videoCount: 0, updatedAt: "2026-10-14T10:00:00Z", skuCount: 260, qualityIssues: ["MISSING_REQUIRED_ATTRIBUTE"] }], total: 1, page: 0, size: 25 } });
    if (key === "catalog/products/7/skus") {
      queries.push(url);
      const pageNo = Number(url.searchParams.get("page"));
      return route.fulfill({ json: { items: Array.from({ length: 25 }, (_, i) => ({ skuId: pageNo * 25 + i, productId: 7, skuCode: `VAR-${pageNo * 25 + i}`, barcode: null, active: true, stockQuantity: 1, options: null })), total: 260, page: pageNo, size: 25, nextAfter: null } });
    }
    if (key === "catalog/products/7/missing-attributes") return route.fulfill({ json: [{ id: 5, code: "garanti", name: "Garanti süresi", requiredByCategory: "Elektronik" }] });
    if (key.endsWith("/codes")) return route.fulfill({ json: [{ id: 1, skuCode: "VAR-0", barcode: null, active: true, stockQuantity: 1 }] });
    if (key.endsWith("/media") || key === "catalog/saved-filters") return route.fulfill({ json: [] });
    return route.fulfill({ status: 404 });
  });
  await page.goto("/urunler");
  await expect(page.getByRole("cell").getByText("Zorunlu özellik eksik", { exact: true })).toBeVisible();
  await page.getByRole("button", { name: "Düzenle", exact: true }).click();
  await expect(page.locator(".catalog-missing-attributes")).toContainText("Garanti süresi (Elektronik kategorisi)");
  expect(queries).toHaveLength(0); // nothing is fetched until the list is opened
  await page.getByText("Ürünün SKU ve barkodları (260)", { exact: true }).click();
  await expect(page.getByText("260 SKU · Sayfa 1 / 11")).toBeVisible();
  await page.getByRole("button", { name: "Sonraki SKU’lar" }).click();
  await expect(page.getByText("260 SKU · Sayfa 2 / 11")).toBeVisible();
  await expect(page.getByText("VAR-25", { exact: true })).toBeVisible();
  expect(queries.at(-1)?.searchParams.get("page")).toBe("1");
});

test("required category attributes: MANAGEMENT edits, CONTENT only reads", async ({ page }) => {
  const state = await mockOps(page, "MANAGEMENT");
  await page.goto("/katalog-sagligi");
  await expect(page.getByRole("heading", { name: "Zorunlu kategori özellikleri" })).toBeVisible();
  await expect(page.getByRole("cell", { name: "Garanti süresi" })).toBeVisible();
  await page.locator("#required-attributes select").selectOption({ label: "Mutfak" });
  await page.getByLabel("Garanti süresi").check();
  await page.getByLabel("Renk", { exact: true }).check();
  await page.getByRole("button", { name: "Zorunlu özellikleri kaydet" }).click();
  await expect(page.getByRole("status").filter({ hasText: "kaydedildi" })).toBeVisible();
  expect(state.puts).toEqual([{ key: "catalog/categories/2/required-attributes", body: { attributeIds: [5, 6] } }]);
});

test("required category attributes are read-only without a management role", async ({ page }) => {
  await mockOps(page, "CONTENT");
  await page.goto("/katalog-sagligi");
  await expect(page.getByRole("cell", { name: "Garanti süresi" })).toBeVisible();
  await expect(page.getByText("yalnız yönetici ve yönetim rolleri değiştirebilir")).toBeVisible();
  await expect(page.getByRole("button", { name: "Zorunlu özellikleri kaydet" })).toHaveCount(0);
});
