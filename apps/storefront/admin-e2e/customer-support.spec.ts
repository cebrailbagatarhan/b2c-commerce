import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Isolated UI responses; no production staff credentials or mutations.
type Reply = { id: number; title: string; category: string; body: string; active: boolean; version: number; createdAt: string; updatedAt: string };

async function mockSupport(page: Page, roles: string[]) {
  const state = {
    requests: [] as string[],
    notes: [] as { id: number; accountId: number; orderKey: string | null; authorName: string; body: string; createdAt: string; editedAt: string | null; editable: boolean }[],
    replies: [
      { id: 1, title: "Kargo bilgisi", category: "Kargo", body: "Merhaba {{musteriAdi}}, {{siparisNo}} kargoda.", active: true, version: 0, createdAt: "2026-10-01T10:00:00Z", updatedAt: "2026-10-01T10:00:00Z" },
      { id: 2, title: "Pasif şablon", category: "Genel", body: "Pasif", active: false, version: 0, createdAt: "2026-10-01T10:00:00Z", updatedAt: "2026-10-01T10:00:00Z" },
    ] as Reply[],
    deleted: [] as number[],
    messages: [] as { requestKey: string; body: string }[],
    renderBodies: [] as unknown[],
  };
  const member = { accountId: 29, email: "customer@example.test", status: "ACTIVE", emailVerifiedAt: "2026-09-01T10:00:00Z", createdAt: "2026-09-01T10:00:00Z", lastLoginAt: null, failedLogin30d: 0, paidOrders: 1, paidRevenue: 129.9 };
  const order = { orderKey: "TEST-29", accountId: 29, email: member.email, status: "PAID", fulfilmentStatus: "UNFULFILLED", currency: "TRY", grandTotal: 129.9, createdAt: "2026-09-01T10:00:00Z", paidAt: "2026-09-01T10:00:00Z" };
  const timelinePage = (pageNo: number) => ({
    total: 30, page: pageNo, size: 25,
    items: pageNo === 0
      ? [
          ...state.notes.map((n) => ({ type: "SUPPORT_NOTE", group: "SUPPORT_NOTE", time: n.createdAt, summary: "Destek notu eklendi (Destek Personeli).", link: null })),
          { type: "ORDER_PAID", group: "ORDER", time: "2026-09-03T08:01:00Z", summary: "TEST-29 siparişinin ödemesi alındı.", link: "/siparisler/TEST-29" },
          { type: "LOGIN_SUMMARY", group: "ACCOUNT", time: "2026-09-02T09:10:00Z", summary: "2026-09-02 günü girişler: 3 başarılı, 1 başarısız.", link: null },
        ]
      : [{ type: "ACCOUNT_EVENT", group: "ACCOUNT", time: "2026-09-01T10:00:00Z", summary: "Hesap oluşturuldu.", link: null }],
  });

  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    const method = route.request().method();
    state.requests.push(`${method} ${path}${url.search}`);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles } });
    if (path === "members/29") return route.fulfill({ json: { member, accessEvents: [], orders: [order] } });
    if (path === "members/29/timeline") return route.fulfill({ json: timelinePage(Number(url.searchParams.get("page") ?? 0)) });
    if (path === "members/29/support-notes" && method === "GET") return route.fulfill({ json: state.notes });
    if (path === "members/29/support-notes" && method === "POST") {
      const body = route.request().postDataJSON() as { requestKey: string; body: string };
      expect(body.requestKey).toMatch(/^[a-f0-9-]{36}$/);
      const note = { id: state.notes.length + 1, accountId: 29, orderKey: null, authorName: "Destek Personeli", body: body.body, createdAt: "2026-10-14T09:00:00Z", editedAt: null, editable: true };
      state.notes.unshift(note);
      return route.fulfill({ status: 201, json: note });
    }
    if (path === "members/29/support-messages") {
      state.messages.push(route.request().postDataJSON() as { requestKey: string; body: string });
      return route.fulfill({ status: 202, json: { notificationId: 5, status: "PENDING", duplicate: false } });
    }
    if (path === "support/canned-replies" && method === "GET") {
      return route.fulfill({ json: roles.includes("SUPPORT") && !roles.includes("ADMIN") ? state.replies.filter((r) => r.active) : state.replies });
    }
    if (path === "support/canned-replies" && method === "POST") {
      const body = route.request().postDataJSON() as Partial<Reply>;
      const reply = { id: 10, title: body.title!, category: body.category!, body: body.body!, active: body.active ?? true, version: 0, createdAt: "2026-10-14T09:00:00Z", updatedAt: "2026-10-14T09:00:00Z" };
      state.replies.push(reply);
      return route.fulfill({ status: 201, json: reply });
    }
    const render = path.match(/^support\/canned-replies\/(\d+)\/render$/);
    if (render) {
      state.renderBodies.push(route.request().postDataJSON());
      return route.fulfill({ json: { text: "Merhaba Test Müşteri, TEST-29 kargoda.", unresolved: [] } });
    }
    const item = path.match(/^support\/canned-replies\/(\d+)$/);
    if (item && method === "PUT") {
      const body = route.request().postDataJSON() as Partial<Reply>;
      const reply = state.replies.find((r) => r.id === Number(item[1]))!;
      expect(body.version).toBe(reply.version);
      Object.assign(reply, { title: body.title, category: body.category, body: body.body, active: body.active, version: reply.version + 1 });
      return route.fulfill({ json: reply });
    }
    if (item && method === "DELETE") {
      state.deleted.push(Number(item[1]));
      state.replies = state.replies.filter((r) => r.id !== Number(item[1]));
      return route.fulfill({ status: 204 });
    }
    if (path === "carrier-shipments/orders/TEST-29") return route.fulfill({ json: { orderKey: "TEST-29", gateway: { enabled: false, provider: "disabled", displayName: "" }, packed: false, canRequest: false, items: [] } });
    if (path === "order-exports/TEST-29") return route.fulfill({ json: { exists: false, gatewayEnabled: false, gatewayProvider: "disabled" } });
    if (path === "orders/TEST-29") return route.fulfill({ json: {
      customerEmail: member.email,
      detail: { order: { orderKey: "TEST-29", status: "PAID", fulfilmentStatus: "UNFULFILLED", grandTotal: 129.9, createdAt: order.createdAt }, lines: [], events: [], shipments: [], invoice: { message: "Fatura düzenlenmedi." } },
      addresses: { shipping: {}, billing: {} }, assignment: { staffId: null, email: null, version: 0 }, notes: [], payments: [], returns: { requests: [] },
    } });
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return state;
}

test("member timeline tab loads lazily, pages, adds notes and queues an e-mail", async ({ page }) => {
  const state = await mockSupport(page, ["SUPPORT"]);
  const errors: string[] = [];
  page.on("pageerror", (error) => errors.push(error.message));
  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/uyeler/29");
  await expect(page.getByRole("heading", { name: "Giriş geçmişi" })).toBeVisible();
  // The default view makes exactly the old requests; the timeline is fetched only on demand.
  expect(state.requests.filter((r) => r !== "GET auth/me")).toEqual(["GET members/29"]);

  await page.getByRole("tab", { name: "Zaman çizelgesi" }).click();
  await expect(page.getByRole("heading", { name: "Zaman çizelgesi", level: 2 })).toBeVisible();
  await expect(page.getByText("2026-09-02 günü girişler: 3 başarılı, 1 başarısız.")).toBeVisible();
  await expect(page.getByRole("link", { name: "TEST-29 siparişinin ödemesi alındı." })).toHaveAttribute("href", "/siparisler/TEST-29");
  await expect(page.getByText("Sayfa 1 / 2")).toBeVisible();
  await page.getByRole("button", { name: "Eski kayıtlar" }).click();
  await expect(page.getByText("Hesap oluşturuldu.")).toBeVisible();
  await page.getByRole("button", { name: "Yeni kayıtlar" }).click();

  // Note composer with a reply template inserted (editable before saving).
  await page.getByRole("button", { name: "Not için hazır yanıt seç", exact: true }).click();
  await page.getByLabel("Not için hazır yanıt şablonu").selectOption({ label: "Kargo · Kargo bilgisi" });
  await expect(page.getByLabel("Not için hazır yanıt şablonu").locator("option")).toHaveCount(2); // placeholder + the one active template
  await page.getByRole("button", { name: "Not için hazır yanıt metne ekle", exact: true }).click();
  await expect(page.getByRole("textbox", { name: /^Destek notu/ })).toHaveValue("Merhaba Test Müşteri, TEST-29 kargoda.");
  expect(state.renderBodies).toEqual([{ accountId: 29, orderKey: null }]);
  await page.getByRole("textbox", { name: /^Destek notu/ }).fill("Müşteri aradı, kargo sorusu.");
  await page.getByRole("button", { name: "Not ekle", exact: true }).click();
  await expect(page.locator(".ops-timeline .ops-text").getByText("Müşteri aradı, kargo sorusu.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Düzenle", exact: true })).toBeVisible();
  // SUPPORT cannot delete notes.
  await expect(page.getByRole("button", { name: "Sil", exact: true })).toHaveCount(0);

  // E-mail is only queued and the UI says so.
  await page.getByRole("textbox", { name: /^Müşteriye gidecek mesaj/ }).fill("Siparişiniz yola çıktı.");
  await page.getByRole("button", { name: "E-posta olarak kuyruğa al" }).click();
  await expect(page.getByRole("status").filter({ hasText: "kuyruğuna alındı" })).toContainText("Teslim edildiği anlamına gelmez");
  expect(state.messages).toHaveLength(1);
  expect(state.messages[0].requestKey).toMatch(/^[a-f0-9-]{36}$/);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  await page.screenshot({ path: "test-results/admin-member-timeline-390.png", fullPage: true });
  expect(errors).toEqual([]);
});

test("order detail composer can insert a rendered reply for the order", async ({ page }) => {
  const state = await mockSupport(page, ["SUPPORT"]);
  await page.goto("/siparisler/TEST-29");
  await expect(page.getByRole("heading", { name: "TEST-29", exact: true })).toBeVisible();
  // The shipment and export panels load after the heading renders: poll instead of racing them.
  await expect.poll(() => state.requests.filter((r) => r !== "GET auth/me").sort()).toEqual(["GET carrier-shipments/orders/TEST-29", "GET order-exports/TEST-29", "GET orders/TEST-29"]);
  await page.getByRole("button", { name: "Not için hazır yanıt seç", exact: true }).click();
  await page.getByLabel("Not için hazır yanıt şablonu").selectOption({ label: "Kargo · Kargo bilgisi" });
  await page.getByRole("button", { name: "Not için hazır yanıt metne ekle", exact: true }).click();
  await expect(page.getByRole("textbox", { name: /^İç not/ })).toHaveValue("Merhaba Test Müşteri, TEST-29 kargoda.");
  expect(state.renderBodies).toEqual([{ accountId: null, orderKey: "TEST-29" }]);
});

test("canned reply management is limited to admin and management", async ({ page }) => {
  const state = await mockSupport(page, ["SUPPORT"]);
  await page.goto("/destek/hazir-yanitlar");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(state.requests).toEqual(["GET auth/me"]);
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).locator('a[href="/destek/hazir-yanitlar"]')).toHaveCount(0);
});

test("management creates, edits and deletes canned replies", async ({ page }) => {
  const state = await mockSupport(page, ["MANAGEMENT"]);
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/destek/hazir-yanitlar");
  await expect(page.getByRole("heading", { name: "Hazır yanıtlar", level: 1 })).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).getByRole("link", { name: "Hazır yanıtlar", exact: true })).toHaveAttribute("aria-current", "page");
  await expect(page.getByRole("row", { name: /Pasif şablon/ })).toContainText("Pasif");

  await page.getByLabel("Başlık").fill("İade bilgisi");
  await page.getByLabel("Kategori").fill("İade");
  await page.getByLabel("Metin").fill("Merhaba {{musteriAdi}}, iade talebiniz alındı.");
  await page.getByRole("button", { name: "Hazır yanıt ekle" }).click();
  await expect(page.getByRole("row", { name: /İade bilgisi/ })).toBeVisible();

  await page.getByRole("button", { name: "İade bilgisi düzenle" }).click();
  await expect(page.getByLabel("Başlık")).toHaveValue("İade bilgisi");
  await page.getByLabel("Başlık").fill("İade bilgisi v2");
  await page.getByRole("button", { name: "Değişiklikleri kaydet" }).click();
  await expect(page.getByRole("row", { name: /İade bilgisi v2/ })).toBeVisible();

  await page.getByRole("button", { name: "Pasif şablon sil" }).click();
  await expect(page.getByRole("row", { name: /Pasif şablon/ })).toHaveCount(0);
  expect(state.deleted).toEqual([2]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(1440);
});
