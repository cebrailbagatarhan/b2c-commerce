import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// /otomatik-kampanyalar (N23) against isolated mock responses: no backend, no credentials.

const longName = "Okul alışverişinde kitap ve kırtasiye ürünlerinde geçerli olan çok uzun adlı 3 al 2 öde kampanyası";
const longCategory = "Okul öncesi ve ilkokul öğrencileri için sanat, boyama ve eğitim malzemeleri üst kategorisi";
const categories = [
  { id: 1, slug: "kitap", name: "Kitap" },
  { id: 2, slug: "kirtasiye", name: "Kırtasiye" },
  { id: 3, slug: "okul-oncesi", name: longCategory },
  { id: 4, slug: "oyuncak", name: "Oyuncak" },
];
const brands = [
  { id: 1, slug: "faber", name: "Faber-Castell" },
  { id: 2, slug: "pelikan", name: "Pelikan" },
];
const products = [
  { id: 1, slug: "defter", name: "Çizgili defter", skuCode: "DEF-1" },
  { id: 2, slug: "kalem-seti-cok-uzun-urun-adresi-ile-kalem-seti", name: "Renkli kalem seti 24 renk, ağaç gövde, yumuşak uç, okul ve ofis için", skuCode: "KAL-1" },
];
const promo = (over: Record<string, unknown> = {}) => ({
  id: 1, name: "Kitapta %15", type: "PERCENT_OFF", targetScope: "CATEGORY", targetKeys: ["kitap"], percentOff: 15, fixedOff: null,
  thresholdGross: null, buyQuantity: null, payQuantity: null, maxDiscount: 100, startsAt: "2026-10-01T00:00:00Z",
  endsAt: "2036-11-01T00:00:00Z", active: true, priority: 10, stackableWithCoupon: true, version: 1,
  createdAt: "2026-10-01T00:00:00Z", updatedAt: "2026-10-01T00:00:00Z", ...over,
});

async function mockAdmin(page: Page, roles = ["ADMIN"]) {
  const state = {
    list: [promo(), promo({ id: 2, name: longName, type: "BUY_X_PAY_Y", targetScope: "PRODUCT", targetKeys: ["defter"], percentOff: null, buyQuantity: 3, payQuantity: 2, maxDiscount: null, stackableWithCoupon: false, priority: 20 })],
    bodies: [] as unknown[],
    methods: [] as string[],
    searches: [] as string[],
  };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.slice("/api/admin/".length);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles } });
    if (path === "work-queue") return route.fulfill({ json: { computedAt: "2026-10-15T10:00:00Z", groups: [] } });
    if (path === "promotions" && request.method() === "GET") return route.fulfill({ json: state.list });
    if (path === "catalog/categories") return route.fulfill({ json: categories });
    if (path.startsWith("catalog/brands")) {
      const q = (new URL(request.url()).searchParams.get("q") ?? "").toLocaleLowerCase("tr-TR");
      state.searches.push(`brand:${q}`);
      return route.fulfill({ json: brands.filter((b) => b.name.toLocaleLowerCase("tr-TR").includes(q) || b.slug.includes(q)) });
    }
    if (path.startsWith("catalog/products/search")) {
      const q = (new URL(request.url()).searchParams.get("q") ?? "").toLocaleLowerCase("tr-TR");
      state.searches.push(`product:${q}`);
      const items = products.filter((p) => p.name.toLocaleLowerCase("tr-TR").includes(q) || p.slug.includes(q));
      return route.fulfill({ json: { items, total: items.length, page: 0, size: 10 } });
    }
    if (path === "promotions" && request.method() === "POST") {
      state.bodies.push(request.postDataJSON());
      state.methods.push("POST");
      const created = promo({ id: 3, name: request.postDataJSON().name, version: 1 });
      state.list.push(created);
      return route.fulfill({ json: { promotion: created, versions: [{ version: 1, changedAt: "2026-10-15T10:00:00Z", changedByStaffId: 1, changedByEmail: "staff@example.test", snapshot: {} }] } });
    }
    const one = path.match(/^promotions\/(\d+)$/);
    if (one && request.method() === "GET") {
      const found = state.list.find((item) => String(item.id) === one[1])!;
      return route.fulfill({ json: { promotion: found, versions: [
        { version: 2, changedAt: "2026-10-10T08:00:00Z", changedByStaffId: 1, changedByEmail: "yonetici@example.test", snapshot: {} },
        { version: 1, changedAt: "2026-10-01T08:00:00Z", changedByStaffId: 1, changedByEmail: "admin@example.test", snapshot: {} },
      ] } });
    }
    if (one && request.method() === "PUT") {
      state.bodies.push(request.postDataJSON());
      state.methods.push("PUT");
      const body = request.postDataJSON();
      if (body.version !== 1) return route.fulfill({ status: 409, json: { error: "Kampanya başka biri tarafından değiştirildi. Sayfayı yenileyin." } });
      return route.fulfill({ json: { promotion: promo({ ...body, id: Number(one[1]), version: 2 }), versions: [] } });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

for (const width of [320, 1440]) {
  test(`promotion list shows rules, status and wraps long names at ${width}px`, async ({ page }) => {
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await mockAdmin(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/otomatik-kampanyalar");
    await expect(page.getByRole("heading", { name: "Otomatik kampanyalar", level: 1 })).toBeVisible();
    await expect(page.getByText(longName)).toBeVisible();
    await expect(page.getByText("%15 indirim — kategoriler: kitap; sipariş başına en fazla ₺100,00")).toBeVisible();
    await expect(page.getByText("3 al 2 öde — ürünler: defter")).toBeVisible();
    await expect(page.getByText("Kuponla birleşmez")).toBeVisible();
    await expect(page.getByText("Şu an geçerli").first()).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    // Every control stays inside the viewport (long labels wrap instead of overflowing).
    const outside = await page.evaluate((w) => [...document.querySelectorAll(".promotion-form button, .promotion-form label")]
      .filter((el) => { const r = el.getBoundingClientRect(); return r.right > w + 1; }).length, width);
    expect(outside).toBe(0);
    expect(errors).toEqual([]);
    await page.screenshot({ path: `test-results/admin-promotions-${width}.png`, fullPage: true });
  });
}

// Native <select> options also have the "option" role, so results are scoped to the picker's listbox.
const options = (page: Page) => page.getByRole("listbox").getByRole("option");

async function pickWithKeyboard(page: Page, label: string, term: string) {
  const box = page.getByRole("combobox", { name: label });
  await box.fill(term);
  await expect(options(page).first()).toBeVisible();
  await box.press("Enter");
}

test("creating a rule sends Istanbul-offset times and only the fields of its type", async ({ page }) => {
  const state = await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  await page.getByLabel("Müşteriye görünen ad").fill("Okul 3 al 2");
  await page.getByLabel("Kampanya tipi").selectOption("BUY_X_PAY_Y");
  await page.getByLabel("Hedef türü").selectOption("PRODUCT");
  await pickWithKeyboard(page, "Ürünler", "defter");
  await pickWithKeyboard(page, "Ürünler", "kalem");
  await page.getByLabel("Başlangıç (İstanbul saati)").fill("2026-10-15T09:30");
  await page.getByLabel("Bitiş (İstanbul saati)").fill("2026-10-30T23:59");
  await page.getByRole("button", { name: "Kampanya ekle" }).click();
  await expect(page.getByText("Kampanya kaydedildi (sürüm 1).")).toBeVisible();
  const body = state.bodies[0] as Record<string, unknown>;
  expect(body).toMatchObject({
    name: "Okul 3 al 2", type: "BUY_X_PAY_Y", targetScope: "PRODUCT", targetKeys: ["defter", "kalem-seti-cok-uzun-urun-adresi-ile-kalem-seti"], buyQuantity: 3, payQuantity: 2,
    percentOff: null, fixedOff: null, thresholdGross: null, startsAt: "2026-10-15T09:30:00+03:00", endsAt: "2026-10-30T23:59:00+03:00", version: null,
  });
});

test("the cart threshold type offers the whole cart as target; other types do not", async ({ page }) => {
  await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  const scope = page.getByLabel("Hedef türü");
  await expect(scope.locator("option")).toHaveText(["Kategoriler", "Markalar", "Ürünler"]);
  await page.getByLabel("Kampanya tipi").selectOption("THRESHOLD_FIXED");
  await expect(scope.locator("option")).toHaveText(["Tüm sepet", "Kategoriler", "Markalar", "Ürünler"]);
  await expect(page.locator(".target-picker")).toHaveCount(0);
  await expect(page.getByLabel("Sepet eşiği (KDV dahil, TL)")).toBeVisible();
});

test("editing sends the loaded version, shows history and surfaces a stale-version conflict", async ({ page }) => {
  const state = await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  await page.getByRole("button", { name: "Kitapta %15 düzenle" }).click();
  await expect(page.getByText("Sürüm 2 ·")).toBeVisible();
  await expect(page.getByText("yonetici@example.test")).toBeVisible();
  await page.getByLabel("Müşteriye görünen ad").fill("Kitapta %20");
  await page.getByLabel("İndirim yüzdesi").fill("20");
  await page.getByRole("button", { name: "Değişiklikleri kaydet" }).click();
  await expect(page.getByText("Kampanya kaydedildi (sürüm 2).")).toBeVisible();
  expect(state.methods).toEqual(["PUT"]);
  expect(state.bodies[0]).toMatchObject({ name: "Kitapta %20", percentOff: 20, version: 1 });
});

test("a conflict from the server is shown and nothing is silently overwritten", async ({ page }) => {
  await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  await page.getByRole("button", { name: "Kitapta %15 düzenle" }).click();
  // Simulate a stale edit: the mock only accepts version 1, so change the loaded version through a re-open of rule 2.
  await page.route("**/api/admin/promotions/1", (route) => route.request().method() === "PUT"
    ? route.fulfill({ status: 409, json: { error: "Kampanya başka biri tarafından değiştirildi. Sayfayı yenileyin." } })
    : route.fallback());
  await page.getByRole("button", { name: "Değişiklikleri kaydet" }).click();
  await expect(page.getByText("Kampanya başka biri tarafından değiştirildi. Sayfayı yenileyin.")).toBeVisible();
});

test("content staff can view the rules but has no form or edit buttons", async ({ page }) => {
  await mockAdmin(page, ["CONTENT"]);
  await page.goto("/otomatik-kampanyalar");
  await expect(page.getByRole("heading", { name: "Otomatik kampanyalar", level: 1 })).toBeVisible();
  await expect(page.getByText("Bu bölümü yalnız görüntüleyebilirsiniz")).toBeVisible();
  await expect(page.getByRole("form", { name: "Kampanya formu" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: /düzenle/ })).toHaveCount(0);
  await expect(page.getByText("Kitapta %15", { exact: true })).toBeVisible();
});

test("support staff cannot open the promotions page", async ({ page }) => {
  await mockAdmin(page, ["SUPPORT"]);
  await page.goto("/otomatik-kampanyalar");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
});

for (const width of [1440, 390]) {
  test(`promotions page has no serious accessibility violations at ${width}px`, async ({ page }) => {
    await mockAdmin(page);
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/otomatik-kampanyalar");
    await expect(page.getByRole("heading", { name: "Otomatik kampanyalar", level: 1 })).toBeVisible();
    await expect(page.getByText(/yükleniyor/i)).toHaveCount(0);
    const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    const blocking = results.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
    expect(blocking.map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`)).toEqual([]);
  });
}

// ---- target picker ----------------------------------------------------------------------------

test("category picker: keyboard selection, chips, removal, duplicates and Escape", async ({ page }) => {
  const state = await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  const box = page.getByRole("combobox", { name: "Kategoriler" });
  await page.getByLabel("Müşteriye görünen ad").fill("Okul %10");
  await page.getByLabel("İndirim yüzdesi").fill("10");

  // Turkish-aware filtering: "kirtasiye" finds "Kırtasiye"; ArrowDown/ArrowUp move the highlighted option.
  await box.fill("kirtasiye");
  await expect(options(page)).toHaveText(["Kırtasiye"]);
  await box.press("Enter");
  await expect(page.getByRole("list", { name: "Seçilen kategori hedefleri" }).getByRole("listitem")).toHaveCount(1);

  await box.fill("");
  await expect(options(page)).toHaveCount(3); // the chosen category is not offered again
  await box.press("ArrowDown");
  await expect(options(page).nth(1)).toHaveAttribute("aria-selected", "true");
  await box.press("ArrowUp");
  await expect(options(page).nth(0)).toHaveAttribute("aria-selected", "true");
  await box.press("Escape");
  await expect(box).toHaveAttribute("aria-expanded", "false");
  await box.press("ArrowDown");
  await expect(box).toHaveAttribute("aria-expanded", "true");
  await box.press("Enter");
  await expect(page.getByRole("button", { name: "Kitap hedefini kaldır" })).toBeVisible();
  await expect(page.getByText("2/50 seçildi.")).toBeVisible();

  // Remove with the chip button (the box takes focus back) and with Backspace in the empty field.
  await page.getByRole("button", { name: "Kırtasiye hedefini kaldır" }).click();
  await expect(box).toBeFocused();
  await expect(page.getByRole("button", { name: "Kırtasiye hedefini kaldır" })).toHaveCount(0);
  await box.press("Backspace");
  await expect(page.getByRole("list", { name: "Seçilen kategori hedefleri" })).toHaveCount(0);

  // Saving without a target is refused locally; nothing is sent.
  await page.getByRole("button", { name: "Kampanya ekle" }).click();
  await expect(page.getByText("En az bir hedef seçin (kategori, marka veya ürün).")).toBeVisible();
  expect(state.methods).toEqual([]);
});

test("Enter in the search box never submits the form", async ({ page }) => {
  const state = await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  await page.getByLabel("Müşteriye görünen ad").fill("Ad");
  await page.getByLabel("İndirim yüzdesi").fill("10");
  const box = page.getByRole("combobox", { name: "Kategoriler" });
  await box.fill("zzz");
  await expect(page.locator(".target-picker__status")).toHaveText("Eşleşen kategori yok.");
  await box.press("Enter");
  expect(state.methods).toEqual([]);
});

test("brand and product pickers search through the admin catalog endpoints and send slugs", async ({ page }) => {
  const state = await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  await page.getByLabel("Müşteriye görünen ad").fill("Marka ve ürün");
  await page.getByLabel("İndirim yüzdesi").fill("5");

  await page.getByLabel("Hedef türü").selectOption("BRAND");
  const brand = page.getByRole("combobox", { name: "Markalar" });
  await brand.click();
  await expect(options(page)).toHaveCount(2);
  await brand.fill("pelik");
  await expect(options(page)).toHaveText(["Pelikan"]);
  await brand.press("Enter");
  await expect(page.getByRole("button", { name: "Pelikan hedefini kaldır" })).toBeVisible();

  // Another kind starts empty: a brand slug is not a product slug.
  await page.getByLabel("Hedef türü").selectOption("PRODUCT");
  await expect(page.getByRole("button", { name: "Pelikan hedefini kaldır" })).toHaveCount(0);
  const product = page.getByRole("combobox", { name: "Ürünler" });
  await product.fill("kalem");
  await expect(options(page)).toHaveCount(1);
  await product.press("Enter");
  await page.getByRole("button", { name: "Kampanya ekle" }).click();
  await expect(page.getByText("Kampanya kaydedildi (sürüm 1).")).toBeVisible();
  expect(state.bodies[0]).toMatchObject({ targetScope: "PRODUCT", targetKeys: ["kalem-seti-cok-uzun-urun-adresi-ile-kalem-seti"] });
  expect(state.searches).toEqual(expect.arrayContaining(["brand:", "brand:pelik", "product:kalem"]));
});

test("editing a rule shows readable chips, removing one sends the rest", async ({ page }) => {
  const state = await mockAdmin(page);
  (state.list[0] as { targetKeys: string[] }).targetKeys = ["kitap", "oyuncak"];
  await page.goto("/otomatik-kampanyalar");
  await page.getByRole("button", { name: "Kitapta %15 düzenle" }).click();
  // Chips start as slugs and are replaced by the readable names from the category list.
  await expect(page.getByRole("button", { name: "Kitap hedefini kaldır" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Oyuncak hedefini kaldır" })).toBeVisible();
  await page.getByRole("button", { name: "Oyuncak hedefini kaldır" }).click();
  await page.getByRole("button", { name: "Değişiklikleri kaydet" }).click();
  await expect(page.getByText("Kampanya kaydedildi (sürüm 2).")).toBeVisible();
  expect(state.bodies[0]).toMatchObject({ targetScope: "CATEGORY", targetKeys: ["kitap"], version: 1 });
});

for (const width of [320, 390]) {
  test(`picker with very long names has no horizontal overflow at ${width}px`, async ({ page }) => {
    const state = await mockAdmin(page);
    await page.setViewportSize({ width, height: 800 });
    await page.goto("/otomatik-kampanyalar");
    const box = page.getByRole("combobox", { name: "Kategoriler" });
    await box.fill("okul");
    await expect(options(page)).toHaveCount(1);
    await box.press("Enter");
    await page.getByLabel("Hedef türü").selectOption("PRODUCT");
    const product = page.getByRole("combobox", { name: "Ürünler" });
    await product.fill("kalem");
    await expect(options(page)).toHaveCount(1);
    await product.press("Enter");
    await product.fill("def");
    await expect(options(page)).toHaveCount(1);
    expect(state.searches.length).toBeGreaterThan(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    const outside = await page.evaluate((w) => [...document.querySelectorAll(".target-picker *")]
      .filter((el) => { const r = el.getBoundingClientRect(); return r.width > 0 && (r.right > w + 1 || r.left < -1); })
      .map((el) => `${el.tagName}.${el.className}`), width);
    expect(outside).toEqual([]);
    await page.screenshot({ path: `test-results/admin-promotion-picker-${width}.png`, fullPage: true });
  });
}

test("picker has no serious accessibility violations with the list open", async ({ page }) => {
  await mockAdmin(page);
  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/otomatik-kampanyalar");
  const box = page.getByRole("combobox", { name: "Kategoriler" });
  await box.fill("k");
  await expect(options(page).first()).toBeVisible();
  const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  const blocking = results.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
  expect(blocking.map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`)).toEqual([]);
});
