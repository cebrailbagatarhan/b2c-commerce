import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const product = { id: 1, sourceKind: "ADMIN", erpProductId: "ADMIN-1", name: "Ana ürün", slug: "ana-urun", description: "", active: true, publicationStatus: "PUBLISHED", publishedAt: null, brandName: "Örnek Marka", categorySlug: "ev", categoryName: "Ev", skuCode: "00129", barcode: "0000012345678", publicPrice: 29.9, stockQuantity: 3, vatRate: 20, imageCount: 0, videoCount: 0, updatedAt: "2026-09-28T10:00:00Z", skuCount: 1, qualityIssues: [] };
const link = (productId: number, name: string, position: number, extra = {}) => ({ productId, slug: name.toLowerCase().replace(/ /g, "-"), name, publicationStatus: "PUBLISHED", active: true, position, visibleOnStore: true, ...extra });

for (const width of [320, 1440]) {
  test(`complementary products: search, add, reorder, remove and save at ${width}px`, async ({ page }) => {
    const requests: string[] = [];
    const saved: { productIds: number[] }[] = [];
    let stored = [link(10, "Pil", 1), link(11, "Kablo", 2, { publicationStatus: "DRAFT", visibleOnStore: false })];
    await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
    await page.route("**/api/admin/**", route => {
      const url = new URL(route.request().url());
      const key = url.pathname.slice("/api/admin/".length);
      const method = route.request().method();
      if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "content@example.test", roles: ["CONTENT"] } });
      if (key === "catalog/categories") return route.fulfill({ json: [{ id: 1, slug: "ev", name: "Ev" }] });
      if (key === "catalog/sync") return route.fulfill({ json: { configured: false, note: "Test", recentRuns: [] } });
      if (key === "catalog/products/search") {
        if ((url.searchParams.get("q") ?? "") === "") return route.fulfill({ json: { items: [product], total: 1, page: 0, size: 25 } });
        requests.push(`search:${url.searchParams.get("q")}`);
        return route.fulfill({ json: { items: [
          { ...product, id: 20, name: "Şarj aleti", slug: "sarj-aleti" },
          { ...product, id: 10, name: "Pil", slug: "pil" },
          { ...product, id: 1, name: "Ana ürün", slug: "ana-urun" },
        ], total: 3, page: 0, size: 8 } });
      }
      if (key === "catalog/products/1/complementary" && method === "GET") { requests.push("list"); return route.fulfill({ json: stored }); }
      if (key === "catalog/products/1/complementary" && method === "PUT") {
        const body = route.request().postDataJSON() as { productIds: number[] };
        saved.push(body);
        const byId: Record<number, ReturnType<typeof link>> = { 10: link(10, "Pil", 0), 11: link(11, "Kablo", 0), 20: link(20, "Şarj aleti", 0) };
        stored = body.productIds.map((id, index) => ({ ...byId[id], position: index + 1 }));
        return route.fulfill({ json: stored });
      }
      if (key.endsWith("/codes")) return route.fulfill({ json: [] });
      if (key.endsWith("/media")) return route.fulfill({ json: [] });
      return route.fulfill({ status: 404 });
    });
    const errors: string[] = [];
    page.on("pageerror", error => errors.push(error.message));
    await page.setViewportSize({ width, height: 950 });
    await page.goto("/urunler");
    await page.getByRole("button", { name: "Düzenle", exact: true }).click();

    // Nothing is requested until the section is opened.
    await expect(page.getByText(/^Bununla birlikte kullanılır \(/)).toBeVisible();
    expect(requests).toEqual([]);
    await page.getByText(/^Bununla birlikte kullanılır \(/).click();
    await expect.poll(() => requests).toEqual(["list"]);
    await expect(page.getByText("Bununla birlikte kullanılır (2)", { exact: true })).toBeVisible();
    await expect(page.getByText(/mağazada görünmüyor/)).toBeVisible();
    await expect(page.getByRole("button", { name: "Tamamlayıcı ürünleri kaydet" })).toBeDisabled();

    // Search then add; the product itself and already linked ones are refused.
    await page.getByLabel("Birlikte kullanılacak ürünü ara").fill("şarj");
    await page.getByRole("button", { name: "Ürünleri bul" }).click();
    await expect.poll(() => requests.at(-1)).toBe("search:şarj");
    await page.getByRole("button", { name: "Listeye ekle: Şarj aleti" }).click();
    await page.getByRole("button", { name: "Listeye ekle: Pil" }).click();
    await expect(page.locator("p[role=alert]")).toContainText("zaten listede");
    await page.getByRole("button", { name: "Listeye ekle: Ana ürün" }).click();
    await expect(page.locator("p[role=alert]")).toContainText("zaten listede ya da ürünün kendisi");
    await expect(page.getByText("Bununla birlikte kullanılır (3)", { exact: true })).toBeVisible();

    // Reorder: move the new product to the top, drop the draft one.
    await page.getByRole("button", { name: "Yukarı taşı: Şarj aleti" }).click();
    await page.getByRole("button", { name: "Yukarı taşı: Şarj aleti" }).click();
    await expect(page.getByRole("button", { name: "Yukarı taşı: Şarj aleti" })).toBeDisabled();
    await page.getByRole("button", { name: "Listeden çıkar: Kablo" }).click();
    await expect(page.getByText("Bununla birlikte kullanılır (2)", { exact: true })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);

    await page.getByRole("button", { name: "Tamamlayıcı ürünleri kaydet" }).click();
    await expect.poll(() => saved.length).toBe(1);
    expect(saved[0]).toEqual({ productIds: [20, 10] });
    await expect(page.getByText("Tamamlayıcı ürünler kaydedildi.")).toBeVisible();
    await expect(page.getByRole("button", { name: "Tamamlayıcı ürünleri kaydet" })).toBeDisabled();
    expect(errors).toEqual([]);
  });
}

test("complementary products: server validation errors are shown and the list is kept", async ({ page }) => {
  await page.route("**/api/csrf", route => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", route => {
    const url = new URL(route.request().url());
    const key = url.pathname.slice("/api/admin/".length);
    if (key === "auth/me") return route.fulfill({ json: { id: 1, email: "content@example.test", roles: ["CONTENT"] } });
    if (key === "catalog/categories") return route.fulfill({ json: [{ id: 1, slug: "ev", name: "Ev" }] });
    if (key === "catalog/sync") return route.fulfill({ json: { configured: false, note: "Test", recentRuns: [] } });
    if (key === "catalog/products/search") return route.fulfill({ json: { items: [product], total: 1, page: 0, size: 25 } });
    if (key === "catalog/products/1/complementary" && route.request().method() === "GET") return route.fulfill({ json: [link(10, "Pil", 1)] });
    if (key === "catalog/products/1/complementary") return route.fulfill({ status: 400, json: { error: "En fazla 12 tamamlayıcı ürün ekleyebilirsin." } });
    if (key.endsWith("/codes") || key.endsWith("/media")) return route.fulfill({ json: [] });
    return route.fulfill({ status: 404 });
  });
  await page.goto("/urunler");
  await page.getByRole("button", { name: "Düzenle", exact: true }).click();
  await page.getByText(/^Bununla birlikte kullanılır \(/).click();
  await page.getByRole("button", { name: "Listeden çıkar: Pil" }).click();
  await page.getByRole("button", { name: "Tamamlayıcı ürünleri kaydet" }).click();
  await expect(page.locator("p[role=alert]")).toContainText("En fazla 12");
  await expect(page.getByRole("button", { name: "Tamamlayıcı ürünleri kaydet" })).toBeEnabled();
});
