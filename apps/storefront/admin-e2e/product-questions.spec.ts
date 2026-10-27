import { brand } from "@29harf/ui/brand";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Isolated UI responses for the Q&A moderation queue; no real staff session or data.
type Q = {
  id: number; key: string; productId: number; productSlug: string; productName: string; question: string;
  askerDisplay: string; status: string; reason: string | null; createdAt: string; publishedAt: string | null;
  moderatedAt: string | null; answer: { author: string; body: string; answeredAt: string; updatedAt: string | null } | null;
};

async function mockQueue(page: Page, roles: string[]) {
  const questions: Q[] = [
    { id: 5, key: "11111111-1111-4111-8111-111111111111", productId: 9, productSlug: "test-urunu", productName: "Test ürünü",
      question: "Bu ürünün garanti süresi kaç yıl?", askerDisplay: "A*** Y.", status: "PENDING", reason: null,
      createdAt: "2026-10-01T10:00:00Z", publishedAt: null, moderatedAt: null, answer: null },
    { id: 6, key: "22222222-2222-4222-8222-222222222222", productId: 9, productSlug: "test-urunu", productName: "Test ürünü",
      question: "Kutu içinden ne çıkıyor?", askerDisplay: "Müşteri", status: "PUBLISHED", reason: null,
      createdAt: "2026-10-02T10:00:00Z", publishedAt: "2026-10-02T11:00:00Z", moderatedAt: null,
      answer: { author: brand.name, body: "Adaptör ve kılavuz.", answeredAt: "2026-10-02T12:00:00Z", updatedAt: null } },
  ];
  const state = { requests: [] as string[], bodies: [] as unknown[], questions };
  const staff = { id: 1, email: "staff@example.test", roles };
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    const method = route.request().method();
    state.requests.push(`${method} ${path}${url.search}`);
    if (path === "auth/me") return route.fulfill({ json: staff });
    if (path === "product-questions" && method === "GET") {
      const status = url.searchParams.get("status") ?? "";
      const unanswered = url.searchParams.get("unanswered") === "true";
      const items = state.questions.filter((q) => (!status || q.status === status) && (!unanswered || !q.answer));
      const counts: Record<string, number> = { PENDING: 0, PUBLISHED: 0, REJECTED: 0, HIDDEN: 0 };
      state.questions.forEach((q) => { counts[q.status] += 1; });
      return route.fulfill({ json: { items, page: 0, size: 25, totalItems: items.length, counts } });
    }
    const action = /^product-questions\/(\d+)\/(publish|reject|hide|answer)$/.exec(path);
    if (action && method === "POST") {
      const question = state.questions.find((q) => q.id === Number(action[1]))!;
      const body = route.request().postDataJSON() as { answer?: string; reason?: string };
      state.bodies.push(body);
      if (action[2] === "publish") question.status = "PUBLISHED";
      if (action[2] === "reject") { question.status = "REJECTED"; question.reason = body.reason ?? null; }
      if (action[2] === "hide") question.status = "HIDDEN";
      if (action[2] === "answer") question.answer = { author: brand.name, body: body.answer!, answeredAt: "2026-10-03T10:00:00Z", updatedAt: null };
      return route.fulfill({ json: question });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

test("moderation queue: answer and publish a pending question", async ({ page }) => {
  const state = await mockQueue(page, ["CONTENT"]);
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/soru-cevap");
  await expect(page.getByRole("heading", { name: "Soru & Cevap", level: 1, exact: true })).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).getByRole("link", { name: "Soru & Cevap", exact: true }))
    .toHaveAttribute("aria-current", "page");
  await expect(page.getByText("Bu ürünün garanti süresi kaç yıl?")).toBeVisible();
  await expect(page.getByText("Kutu içinden ne çıkıyor?")).toHaveCount(0); // default filter: pending
  await expect(page.getByRole("link", { name: "Test ürünü" })).toHaveAttribute("href", "/urunler/9");
  expect(state.requests.filter((r) => r !== "GET auth/me")).toEqual(["GET product-questions?status=PENDING&productSlug=&unanswered=false&page=0&size=25"]);

  await page.getByRole("button", { name: "Aç" }).click();
  await page.getByLabel(/^Cevap/).fill("Garanti süresi 2 yıldır.");
  await page.getByRole("button", { name: "Cevabı kaydet" }).click();
  await expect(page.getByText("Cevap kaydedildi.")).toBeVisible();
  await page.getByRole("button", { name: "Yayımla", exact: true }).click();
  await expect(page.getByText("Soru yayımlandı.")).toBeVisible();
  expect(state.requests).toContain("POST product-questions/5/answer");
  expect(state.requests).toContain("POST product-questions/5/publish");
  expect(state.bodies[0]).toEqual({ answer: "Garanti süresi 2 yıldır." });
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(1440);
  expect(errors).toEqual([]);
});

test("rejecting needs a reason and unanswered filter is sent to the API", async ({ page }) => {
  const state = await mockQueue(page, ["SUPPORT"]);
  await page.goto("/soru-cevap");
  await page.getByRole("button", { name: "Aç" }).click();
  await page.getByRole("button", { name: "Reddet" }).click();
  await expect(page.locator("p[role=alert]")).toContainText("Ret gerekçesi");
  expect(state.requests.some((r) => r.includes("/reject"))).toBe(false);
  await page.getByLabel(/^Ret gerekçesi/).fill("Ürünle ilgisiz");
  await page.getByRole("button", { name: "Reddet" }).click();
  await expect(page.getByText("Soru reddedildi.")).toBeVisible();
  expect(state.bodies.at(-1)).toEqual({ reason: "Ürünle ilgisiz" });

  await page.getByRole("button", { name: /^Tümü/ }).click();
  await page.getByLabel("Yalnız cevapsızlar").check();
  await expect.poll(() => state.requests.some((r) => r.includes("unanswered=true") && r.includes("status=&"))).toBe(true);
});

test("warehouse staff have no Q&A menu entry and are blocked on the direct URL", async ({ page }) => {
  const state = await mockQueue(page, ["WAREHOUSE"]);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/");
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).locator('a[href="/soru-cevap"]')).toHaveCount(0);
  state.requests.length = 0;
  await page.goto("/soru-cevap");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(state.requests.filter((r) => r.startsWith("GET product-questions"))).toEqual([]);
});
