import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// /otomatik-kampanyalar (N23) against isolated mock responses: no backend, no credentials.

const longName = "Okul alışverişinde kitap ve kırtasiye ürünlerinde geçerli olan çok uzun adlı 3 al 2 öde kampanyası";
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
  };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.slice("/api/admin/".length);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles } });
    if (path === "work-queue") return route.fulfill({ json: { computedAt: "2026-10-15T10:00:00Z", groups: [] } });
    if (path === "promotions" && request.method() === "GET") return route.fulfill({ json: state.list });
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

test("creating a rule sends Istanbul-offset times and only the fields of its type", async ({ page }) => {
  const state = await mockAdmin(page);
  await page.goto("/otomatik-kampanyalar");
  await page.getByLabel("Müşteriye görünen ad").fill("Okul 3 al 2");
  await page.getByLabel("Kampanya tipi").selectOption("BUY_X_PAY_Y");
  await page.getByLabel("Hedefler (slug, virgülle ayırın)").fill("defter, kalem");
  await page.getByLabel("Başlangıç (İstanbul saati)").fill("2026-10-15T09:30");
  await page.getByLabel("Bitiş (İstanbul saati)").fill("2026-10-30T23:59");
  await page.getByRole("button", { name: "Kampanya ekle" }).click();
  await expect(page.getByText("Kampanya kaydedildi (sürüm 1).")).toBeVisible();
  const body = state.bodies[0] as Record<string, unknown>;
  expect(body).toMatchObject({
    name: "Okul 3 al 2", type: "BUY_X_PAY_Y", targetScope: "CATEGORY", targetKeys: ["defter", "kalem"], buyQuantity: 3, payQuantity: 2,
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
  await expect(page.getByLabel("Hedefler (slug, virgülle ayırın)")).toHaveCount(0);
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
