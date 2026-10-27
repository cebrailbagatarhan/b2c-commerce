import { brand } from "@29harf/ui/brand";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Isolated UI responses for the review moderation queue; no real staff session or data.
type R = {
  id: number; key: string; productId: number; productSlug: string; productName: string; rating: number;
  title: string | null; body: string | null; reviewerDisplay: string; status: string; reason: string | null;
  createdAt: string; publishedAt: string | null; moderatedAt: string | null; skuCode: string; orderKey: string;
  fullyRefunded: boolean; countsTowardRating: boolean;
  reply: { author: string; body: string; repliedAt: string; updatedAt: string | null } | null;
};

async function mockQueue(page: Page, roles: string[]) {
  const reviews: R[] = [
    { id: 5, key: "11111111-1111-4111-8111-111111111111", productId: 9, productSlug: "test-urunu", productName: "Test ürünü",
      rating: 5, title: "Çok memnun kaldım", body: "Ürün tam beklediğim gibi geldi, paketleme de çok iyiydi.", reviewerDisplay: "A*** Y.",
      status: "PENDING", reason: null, createdAt: "2026-10-01T10:00:00Z", publishedAt: null, moderatedAt: null,
      skuCode: "SKU-1", orderKey: "ORD-1", fullyRefunded: false, countsTowardRating: false, reply: null },
    { id: 6, key: "22222222-2222-4222-8222-222222222222", productId: 9, productSlug: "test-urunu", productName: "Test ürünü",
      rating: 2, title: null, body: null, reviewerDisplay: "Müşteri",
      status: "PUBLISHED", reason: null, createdAt: "2026-10-02T10:00:00Z", publishedAt: "2026-10-02T11:00:00Z", moderatedAt: null,
      skuCode: "SKU-1", orderKey: "ORD-2", fullyRefunded: true, countsTowardRating: false, reply: null },
  ];
  const state = { requests: [] as string[], bodies: [] as unknown[], reviews };
  const staff = { id: 1, email: "staff@example.test", roles };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    const method = route.request().method();
    state.requests.push(`${method} ${path}${url.search}`);
    if (path === "auth/me") return route.fulfill({ json: staff });
    if (path === "product-reviews" && method === "GET") {
      const status = url.searchParams.get("status") ?? "";
      const items = state.reviews.filter((r) => !status || r.status === status);
      const counts: Record<string, number> = { PENDING: 0, PUBLISHED: 0, REJECTED: 0, HIDDEN: 0 };
      state.reviews.forEach((r) => { counts[r.status] += 1; });
      return route.fulfill({ json: { items, page: 0, size: 25, totalItems: items.length, counts } });
    }
    const action = /^product-reviews\/(\d+)\/(publish|reject|hide|reply)$/.exec(path);
    if (action && method === "POST") {
      const review = state.reviews.find((r) => r.id === Number(action[1]))!;
      const body = route.request().postDataJSON() as { reply?: string; reason?: string };
      state.bodies.push(body);
      if (action[2] === "publish") { review.status = "PUBLISHED"; review.countsTowardRating = true; }
      if (action[2] === "reject") { review.status = "REJECTED"; review.reason = body.reason ?? null; }
      if (action[2] === "hide") review.status = "HIDDEN";
      if (action[2] === "reply") review.reply = { author: brand.name, body: body.reply!, repliedAt: "2026-10-03T10:00:00Z", updatedAt: null };
      return route.fulfill({ json: review });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

test("moderation queue: reply to and publish a pending review", async ({ page }) => {
  const state = await mockQueue(page, ["CONTENT"]);
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/degerlendirmeler");
  await expect(page.getByRole("heading", { name: "Değerlendirmeler", level: 1, exact: true })).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).getByRole("link", { name: "Değerlendirmeler", exact: true }))
    .toHaveAttribute("aria-current", "page");
  await expect(page.getByText("Çok memnun kaldım")).toBeVisible();
  await expect(page.getByText("Yalnız puan")).toHaveCount(0); // default filter: pending
  expect(state.requests.filter((r) => r !== "GET auth/me")).toEqual(["GET product-reviews?status=PENDING&productSlug=&page=0&size=25"]);

  await page.getByRole("button", { name: "Aç" }).click();
  await expect(page.getByText("sipariş ORD-1, SKU SKU-1")).toBeVisible();
  await page.getByLabel(/^Mağaza yanıtı/).fill("Teşekkür ederiz.");
  await page.getByRole("button", { name: "Yanıtı kaydet" }).click();
  await expect(page.getByText("Yanıt kaydedildi.")).toBeVisible();
  await page.getByRole("button", { name: "Yayımla", exact: true }).click();
  await expect(page.getByText("Değerlendirme yayımlandı.")).toBeVisible();
  expect(state.requests).toContain("POST product-reviews/5/reply");
  expect(state.requests).toContain("POST product-reviews/5/publish");
  expect(state.bodies[0]).toEqual({ reply: "Teşekkür ederiz." });
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(1440);
  expect(errors).toEqual([]);
});

test("rejecting needs a reason; refunded published reviews are flagged", async ({ page }) => {
  const state = await mockQueue(page, ["SUPPORT"]);
  await page.goto("/degerlendirmeler");
  await page.getByRole("button", { name: "Aç" }).click();
  await page.getByRole("button", { name: "Reddet" }).click();
  await expect(page.locator("p[role=alert]")).toContainText("Ret gerekçesi");
  expect(state.requests.some((r) => r.includes("/reject"))).toBe(false);
  await page.getByLabel(/^Ret gerekçesi/).fill("Ürünle ilgisiz");
  await page.getByRole("button", { name: "Reddet" }).click();
  await expect(page.getByText("Değerlendirme reddedildi.")).toBeVisible();
  expect(state.bodies.at(-1)).toEqual({ reason: "Ürünle ilgisiz" });

  await page.getByRole("button", { name: /^Yayında/ }).click();
  await expect(page.getByText("İade nedeniyle puana sayılmıyor")).toBeVisible();
  await expect(page.getByText("Yalnız puan")).toBeVisible();
});

test("warehouse staff have no review menu entry and are blocked on the direct URL", async ({ page }) => {
  const state = await mockQueue(page, ["WAREHOUSE"]);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/");
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).locator('a[href="/degerlendirmeler"]')).toHaveCount(0);
  state.requests.length = 0;
  await page.goto("/degerlendirmeler");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(state.requests.filter((r) => r.startsWith("GET product-reviews"))).toEqual([]);
});

test("review queue fits a 320px phone without horizontal page scroll", async ({ page }) => {
  await mockQueue(page, ["CONTENT"]);
  await page.setViewportSize({ width: 320, height: 800 });
  await page.goto("/degerlendirmeler");
  await expect(page.getByText("Çok memnun kaldım")).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320);
});
