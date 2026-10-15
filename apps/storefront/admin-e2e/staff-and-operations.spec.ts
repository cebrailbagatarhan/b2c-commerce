import { expect, test, type Page, type Route } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Browser coverage for staff, audit, payment reconciliation, catalog health, system health and the
// notification queue. Isolated UI responses; no real staff session, credentials or data.
type Req = { method: string; path: string; search: string; body: unknown };
type Handler = (req: Req, route: Route) => Promise<boolean> | boolean;

const TIME = "2026-10-03T08:00:00Z";
const me = (roles: string[], extra: Record<string, unknown> = {}) => ({ id: 1, email: "admin@example.test", roles, ...extra });

async function boot(page: Page, staff: () => unknown, handler: Handler) {
  const requests: Req[] = [];
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    const method = route.request().method();
    if (path === "auth/me") return route.fulfill({ json: staff() });
    const req: Req = { method, path, search: url.search, body: method === "GET" ? undefined : route.request().postDataJSON() };
    requests.push(req);
    if (await handler(req, route)) return;
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  const find = (method: string, path: string) => requests.filter((r) => r.method === method && r.path === path);
  return { requests, find };
}

const member = (over: Record<string, unknown> = {}) => ({
  id: 2, email: "depo@example.test", displayName: "Depo Personeli", status: "ACTIVE", roles: ["WAREHOUSE"],
  mustChangePassword: false, version: 1, createdAt: TIME, updatedAt: TIME, ...over,
});

// ---- /personel ---------------------------------------------------------------------------------

test("staff list creates an account with the chosen role and refreshes the list", async ({ page }) => {
  const accounts = [member()];
  const api = await boot(page, () => me(["ADMIN"]), (req, route) => {
    if (req.method === "GET" && req.path === "staff") { route.fulfill({ json: { items: accounts, page: 0, size: 25, total: accounts.length } }); return true; }
    if (req.method === "POST" && req.path === "staff") {
      const body = req.body as { email: string; displayName: string; roles: string[] };
      accounts.push(member({ id: 3, email: body.email, displayName: body.displayName, roles: body.roles, mustChangePassword: true }));
      route.fulfill({ status: 201, json: accounts[accounts.length - 1] });
      return true;
    }
    return false;
  });
  await page.goto("/personel");
  await expect(page.getByRole("heading", { name: "Personel", level: 1 })).toBeVisible();
  await expect(page.getByRole("cell", { name: "depo@example.test", exact: true })).toBeVisible();

  // Too-short password is rejected in the browser before any request is sent.
  await page.getByLabel("E-posta", { exact: true }).fill("destek@example.test");
  await page.getByLabel("Geçici parola (10-128 karakter)").fill("Kisa-1");
  await page.getByRole("button", { name: "Personel oluştur" }).click();
  expect(api.find("POST", "staff")).toHaveLength(0);

  await page.getByLabel("Ad soyad").fill("Destek Personeli");
  await page.getByLabel("Geçici parola (10-128 karakter)").fill("Gecici-Parola-123");
  await page.getByRole("button", { name: "Personel oluştur" }).click();

  await expect.poll(() => api.find("POST", "staff").length).toBe(1);
  expect(api.find("POST", "staff")[0].body).toEqual({
    email: "destek@example.test", displayName: "Destek Personeli", roles: ["SUPPORT"], password: "Gecici-Parola-123",
  });
  await expect(page.locator(".admin-alert[role=status]")).toContainText("destek@example.test oluşturuldu");
  await expect(page.getByRole("cell", { name: /destek@example.test \(parola değişimi bekliyor\)/ })).toBeVisible();
  // The form resets so the temporary password does not linger in the DOM.
  await expect(page.getByLabel("Geçici parola (10-128 karakter)")).toHaveValue("");
});

test("staff list filters are sent to the API", async ({ page }) => {
  const api = await boot(page, () => me(["ADMIN"]), (req, route) => {
    if (req.path === "staff") { route.fulfill({ json: { items: [member()], page: 0, size: 25, total: 1 } }); return true; }
    return false;
  });
  await page.goto("/personel");
  await expect(page.getByRole("cell", { name: "depo@example.test", exact: true })).toBeVisible();
  await page.getByLabel("E-posta veya ad").fill("depo");
  await page.locator("select[name=status]").selectOption("ACTIVE");
  await page.locator("select[name=role]").selectOption("WAREHOUSE");
  await page.getByRole("button", { name: "Filtrele" }).click();
  await expect.poll(() => api.requests.some((r) => r.path === "staff" && /q=depo/.test(r.search) && /status=ACTIVE/.test(r.search) && /role=WAREHOUSE/.test(r.search))).toBe(true);
});

test("temporary password stays visible after reset, survives a later save, and is hidden on request", async ({ page }) => {
  let account = member({ version: 1 });
  const api = await boot(page, () => me(["ADMIN"]), (req, route) => {
    if (req.method === "GET" && req.path === "staff/2") { route.fulfill({ json: account }); return true; }
    if (req.method === "POST" && req.path === "staff/2/reset-password") {
      account = member({ version: 2, mustChangePassword: true });
      route.fulfill({ json: { staff: account, temporaryPassword: "Tmp-Pass-4567-xyz" } });
      return true;
    }
    if (req.method === "PATCH" && req.path === "staff/2") {
      account = member({ version: 3, displayName: (req.body as { displayName: string }).displayName, mustChangePassword: true });
      route.fulfill({ json: account });
      return true;
    }
    return false;
  });
  page.on("dialog", (dialog) => void dialog.accept());
  await page.goto("/personel/2");
  await expect(page.getByRole("heading", { name: "Depo Personeli", level: 1 })).toBeVisible();

  await page.getByRole("button", { name: "Parolayı sıfırla" }).click();
  await expect.poll(() => api.find("POST", "staff/2/reset-password").length).toBe(1);
  const temporary = page.getByText("Tmp-Pass-4567-xyz", { exact: true });
  await expect(temporary).toBeVisible();
  await expect(page.getByRole("cell", { name: "Bekliyor", exact: true })).toBeVisible();

  // Regression (14 Oct): the version bump from the reset response must not remount the editor and
  // discard the password; a later save must not either.
  await page.getByLabel("Ad soyad").fill("Depo Sorumlusu");
  await page.getByRole("button", { name: "Kaydet" }).click();
  await expect.poll(() => api.find("PATCH", "staff/2").length).toBe(1);
  expect(api.find("PATCH", "staff/2")[0].body).toEqual({ displayName: "Depo Sorumlusu", roles: ["WAREHOUSE"], version: 2 });
  await expect(page.locator(".admin-alert[role=status]")).toContainText("Değişiklikler kaydedildi.");
  await expect(temporary).toBeVisible();

  await page.getByRole("button", { name: "Gizle" }).click();
  await expect(temporary).toHaveCount(0);
});

test("own account cannot be disabled or reset, and deactivating another account asks for no extra input", async ({ page }) => {
  let account = member({ id: 1, email: "admin@example.test", displayName: "Yönetici", roles: ["ADMIN"] });
  const api = await boot(page, () => me(["ADMIN"]), (req, route) => {
    if (req.path === "staff/1") { route.fulfill({ json: account }); return true; }
    if (req.path === "staff/2") { route.fulfill({ json: member() }); return true; }
    if (req.method === "POST" && req.path === "staff/2/deactivate") { route.fulfill({ json: member({ status: "DISABLED" }) }); return true; }
    return false;
  });
  await page.goto("/personel/1");
  await expect(page.getByText("Kendi hesabınızı burada devre dışı bırakamaz")).toBeVisible();
  await expect(page.getByRole("button", { name: "Parolayı sıfırla" })).toHaveCount(0);
  await expect(page.getByRole("checkbox", { name: /Yönetici \(ADMIN\)/ })).toBeDisabled();

  await page.goto("/personel/2");
  await page.getByRole("button", { name: "Hesabı devre dışı bırak" }).click();
  await expect.poll(() => api.find("POST", "staff/2/deactivate").length).toBe(1);
  await expect(page.locator(".admin-alert[role=status]")).toContainText("devre dışı bırakıldı");
  await expect(page.getByRole("button", { name: "Hesabı etkinleştir" })).toBeVisible();
  account = member();
});

// ---- forced password change ----------------------------------------------------------------------

test("a staff member with a temporary password must set their own before reaching the panel", async ({ page }) => {
  let mustChange = true;
  const api = await boot(page, () => me(["SUPPORT"], { mustChangePassword: mustChange }), (req, route) => {
    if (req.method === "POST" && req.path === "auth/password") { mustChange = false; route.fulfill({ status: 204 }); return true; }
    if (req.path === "work-queue") { route.fulfill({ json: { computedAt: TIME, groups: [] } }); return true; }
    if (req.path === "catalog-health") { route.fulfill({ json: { computedAt: TIME, publishedProducts: 0, totalIssues: 0, rules: [] } }); return true; }
    if (req.path === "system-health") { route.fulfill({ json: { overall: "ok", computedAt: TIME, checks: [], deadItems: [] } }); return true; }
    if (req.path === "overview") { route.fulfill({ json: { membersTotal: 0, membersVerified: 0, activeMembers7d: 0, logins7d: 0, paidOrders7d: 0, revenue7d: 0, paidOrders30d: 0, revenue30d: 0 } }); return true; }
    return false;
  });
  await page.goto("/personel");
  await expect(page.getByRole("heading", { name: "Parolanızı değiştirin", level: 1 })).toBeVisible();
  // No navigation or data is available while the password is temporary.
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" })).toHaveCount(0);
  expect(api.requests).toEqual([]);

  const current = page.getByLabel("Geçici / mevcut parola");
  const next = page.getByLabel("Yeni parola (en az 10 karakter)");
  const again = page.getByLabel("Yeni parola (tekrar)");
  await current.fill("Gecici-Parola-123");
  await next.fill("Yeni-Parola-456-abc");
  await again.fill("Yeni-Parola-456-abd");
  await page.getByRole("button", { name: "Parolayı değiştir" }).click();
  await expect(page.locator(".admin-alert")).toContainText("tekrarı eşleşmiyor");
  expect(api.find("POST", "auth/password")).toHaveLength(0);

  await again.fill("Yeni-Parola-456-abc");
  await page.getByRole("button", { name: "Parolayı değiştir" }).click();
  await expect.poll(() => api.find("POST", "auth/password").length).toBe(1);
  expect(api.find("POST", "auth/password")[0].body).toEqual({ currentPassword: "Gecici-Parola-123", newPassword: "Yeni-Parola-456-abc" });
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Parolanızı değiştirin" })).toHaveCount(0);
});

test("forced password change shows the server error and can be abandoned with logout", async ({ page }) => {
  const api = await boot(page, () => me(["SUPPORT"], { mustChangePassword: true }), (req, route) => {
    if (req.path === "auth/password") { route.fulfill({ status: 400, json: { error: "Mevcut parola hatalı." } }); return true; }
    if (req.path === "auth/logout") { route.fulfill({ status: 204 }); return true; }
    return false;
  });
  await page.goto("/");
  await page.getByLabel("Geçici / mevcut parola").fill("yanlis-parola-123");
  await page.getByLabel("Yeni parola (en az 10 karakter)").fill("Yeni-Parola-456-abc");
  await page.getByLabel("Yeni parola (tekrar)").fill("Yeni-Parola-456-abc");
  await page.getByRole("button", { name: "Parolayı değiştir" }).click();
  await expect(page.locator(".admin-alert")).toContainText("Mevcut parola hatalı.");
  await expect(page.getByRole("heading", { name: "Parolanızı değiştirin" })).toBeVisible();

  await page.getByRole("button", { name: "Çıkış", exact: true }).click();
  await expect.poll(() => api.find("POST", "auth/logout").length).toBe(1);
  await expect(page.getByRole("heading", { name: "Operasyon merkezi" })).toBeVisible();
});

// ---- /denetim --------------------------------------------------------------------------------------

test("audit log filters, pagination and empty state", async ({ page }) => {
  const event = (id: number, action: string) => ({ id, actorId: 1, actorEmail: "admin@example.test", action, targetType: "STAFF_ACCOUNT", targetKey: "2", metadata: { reason: "test" }, createdAt: TIME });
  const api = await boot(page, () => me(["ADMIN"]), (req, route) => {
    if (req.path !== "audit-events") return false;
    const params = new URLSearchParams(req.search);
    if (params.get("action") === "YOK_BOYLE_ISLEM") { route.fulfill({ json: { items: [], page: 0, size: 50, total: 0 } }); return true; }
    const pageNo = Number(params.get("page") ?? 0);
    route.fulfill({ json: { items: [event(pageNo * 2 + 1, pageNo ? "STAFF_UPDATED" : "STAFF_CREATED")], page: pageNo, size: 50, total: 120 } });
    return true;
  });
  await page.goto("/denetim");
  await expect(page.getByRole("heading", { name: "Denetim kaydı", level: 1 })).toBeVisible();
  await expect(page.getByRole("cell", { name: "STAFF_CREATED", exact: true })).toBeVisible();
  await expect(page.getByText("Sayfa 1 · 120 kayıt")).toBeVisible();

  await page.getByRole("button", { name: "Sonraki" }).click();
  await expect(page.getByRole("cell", { name: "STAFF_UPDATED", exact: true })).toBeVisible();
  await expect(page.getByText("Sayfa 2 · 120 kayıt")).toBeVisible();
  await expect.poll(() => api.requests.some((r) => /page=1/.test(r.search))).toBe(true);

  await page.getByLabel("İşlemi yapan (e-posta)").fill("admin@example.test");
  await page.getByLabel("İşlem (ör. STAFF_, CATALOG_)").fill("STAFF_");
  await page.getByLabel("Hedef türü").selectOption("STAFF_ACCOUNT");
  await page.getByLabel("Başlangıç tarihi").fill("2026-10-01");
  await page.getByLabel("Bitiş tarihi").fill("2026-10-03");
  await page.getByRole("button", { name: "Filtrele" }).click();
  await expect.poll(() => api.requests.some((r) => {
    const p = new URLSearchParams(r.search);
    return p.get("actor") === "admin@example.test" && p.get("action") === "STAFF_" && p.get("targetType") === "STAFF_ACCOUNT"
      && p.get("from") === "2026-10-01" && p.get("to") === "2026-10-03" && p.get("page") === "0";
  })).toBe(true);
  // Filtering returns to the first page.
  await expect(page.getByText("Sayfa 1 · 120 kayıt")).toBeVisible();

  await page.getByLabel("İşlem (ör. STAFF_, CATALOG_)").fill("YOK_BOYLE_ISLEM");
  await page.getByRole("button", { name: "Filtrele" }).click();
  await expect(page.getByText("Bu filtrelerle kayıt bulunamadı.")).toBeVisible();
});

// ---- /odeme-uzlastirma -----------------------------------------------------------------------------

function reconciliationMock(roles: string[]) {
  const state = { resolved: false };
  const row = () => ({
    orderKey: "ORD-PAY-1", orderStatus: state.resolved ? "PAID" : "PAYMENT_REVIEW", grandTotal: 129.9, currency: "TRY", attemptKey: "att-1",
    attemptStatus: "CAPTURED", provider: "fake", jobId: 11, reason: "LATE_PAYMENT_AFTER_RESERVATION_EXPIRY",
    jobStatus: state.resolved ? "DONE" : "DEAD", jobAttempts: 3, lastError: null, openedAt: TIME, resolvedAt: state.resolved ? TIME : null,
  });
  const detail = () => ({
    order: { orderKey: "ORD-PAY-1", status: state.resolved ? "PAID" : "PAYMENT_REVIEW", currency: "TRY", grandTotal: 129.9, reservationExpiresAt: TIME, paidAt: null, createdAt: TIME },
    attempts: [{ attemptKey: "att-1", attemptNo: 1, provider: "fake", status: "CAPTURED", amount: 129.9, currency: "TRY", captureReference: "cap-1", failureCode: null, createdAt: TIME }],
    jobs: [{ id: 11, attemptKey: "att-1", reason: "LATE_PAYMENT_AFTER_RESERVATION_EXPIRY", status: state.resolved ? "DONE" : "DEAD", attempts: 3, lastError: null, createdAt: TIME, resolvedAt: state.resolved ? TIME : null, resolutionNote: state.resolved ? "İade yapıldı" : null }],
    events: [{ provider: "fake", providerEventId: "evt-1", source: "WEBHOOK", status: "CAPTURED", amount: 129.9, currency: "TRY", outcome: "LATE_CAPTURE_REVIEW", receivedAt: TIME, attemptKey: "att-1" }],
  });
  const handler: Handler = (req, route) => {
    if (req.method === "GET" && req.path === "payments/reconciliation") {
      const wanted = new URLSearchParams(req.search).get("state");
      const items = wanted === "resolved" ? (state.resolved ? [row()] : []) : wanted === "open" ? (state.resolved ? [] : [row()]) : [row()];
      route.fulfill({ json: { items, page: 0, size: 50, hasNext: false } });
      return true;
    }
    if (req.method === "GET" && req.path === "payments/reconciliation/ORD-PAY-1") { route.fulfill({ json: detail() }); return true; }
    if (req.method === "POST" && req.path === "payments/reconciliation/ORD-PAY-1/retry") { route.fulfill({ json: { providerStatus: "PENDING", outcome: "PROVIDER_PENDING", orderStatus: "PAYMENT_REVIEW" } }); return true; }
    if (req.method === "POST" && req.path === "payments/reconciliation/ORD-PAY-1/resolve") { state.resolved = true; route.fulfill({ json: {} }); return true; }
    return false;
  };
  return { state, handler, roles };
}

test("payment reconciliation: inspect, retry the provider query and resolve with a note", async ({ page }) => {
  const mock = reconciliationMock(["MANAGEMENT"]);
  const api = await boot(page, () => me(mock.roles), mock.handler);
  await page.goto("/odeme-uzlastirma");
  await expect(page.getByRole("heading", { name: "Ödeme uzlaştırma", level: 1 })).toBeVisible();
  await expect(page.getByRole("cell", { name: /Rezervasyon süresi sonrası gelen ödeme/ })).toBeVisible();
  await page.getByRole("button", { name: "Ayrıntı" }).click();
  const detail = page.getByRole("region", { name: "ORD-PAY-1 uzlaştırma ayrıntısı" });
  await expect(detail.getByRole("heading", { name: "ORD-PAY-1" })).toBeVisible();

  await detail.getByRole("button", { name: "Yeniden dene" }).click();
  await expect.poll(() => api.find("POST", "payments/reconciliation/ORD-PAY-1/retry").length).toBe(1);
  // The list reloads after the action and remounts the detail; the result must still be on screen.
  await expect(detail.getByRole("status")).toContainText("Sağlayıcıda hâlâ bekliyor");

  // A too-short note is refused in the browser; no request is sent.
  await detail.getByLabel("Çözüm notu (zorunlu)").fill("kısa");
  await detail.getByRole("button", { name: "Çözüldü olarak işaretle" }).click();
  await expect(detail.getByRole("alert")).toContainText("en az 5 karakter");
  expect(api.find("POST", "payments/reconciliation/ORD-PAY-1/resolve")).toHaveLength(0);

  await detail.getByLabel("Çözüm notu (zorunlu)").fill("İade yapıldı, dekont 4412");
  await detail.getByRole("button", { name: "Çözüldü olarak işaretle" }).click();
  await expect.poll(() => api.find("POST", "payments/reconciliation/ORD-PAY-1/resolve").length).toBe(1);
  expect(api.find("POST", "payments/reconciliation/ORD-PAY-1/resolve")[0].body).toEqual({ note: "İade yapıldı, dekont 4412" });
  await expect(detail.getByRole("status")).toContainText("Kayıt çözüldü olarak işaretlendi.");
  // Once resolved the list (open filter) is empty and the action buttons are gone.
  await expect(page.getByText("Bu durumda uzlaştırma kaydı bulunmuyor.")).toBeVisible();
  await expect(detail.getByRole("button", { name: "Yeniden dene" })).toHaveCount(0);

  await page.locator(".invoice-filter select").selectOption("resolved");
  await expect.poll(() => api.requests.some((r) => r.path === "payments/reconciliation" && /state=resolved/.test(r.search))).toBe(true);
  await expect(page.getByRole("cell", { name: /Çözüldü/ }).first()).toBeVisible();
});

test("payment reconciliation is view-only for support staff", async ({ page }) => {
  const mock = reconciliationMock(["SUPPORT"]);
  await boot(page, () => me(mock.roles), mock.handler);
  await page.goto("/odeme-uzlastirma");
  await page.getByRole("button", { name: "Ayrıntı" }).click();
  await expect(page.getByText("Bu ekranda yalnızca görüntüleme yetkiniz var.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Yeniden dene" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Çözüldü olarak işaretle" })).toHaveCount(0);
});

// ---- /katalog-sagligi ------------------------------------------------------------------------------

test("catalog health cards drill down to the matching product list", async ({ page }) => {
  const rule = (code: string, title: string, count: number, severity: string) => ({
    code, title, description: `${title} açıklaması`, severity, count, publication: "PUBLISHED", quality: code,
    href: `/urunler?publication=PUBLISHED&quality=${code}`,
  });
  const api = await boot(page, () => me(["ADMIN"]), (req, route) => {
    if (req.path === "catalog-health") {
      route.fulfill({ json: { computedAt: TIME, publishedProducts: 10, totalIssues: 3, rules: [rule("MISSING_IMAGE", "Görseli olmayan ürün", 3, "high"), rule("NO_STOCK", "Stoğu olmayan ürün", 0, "medium")] } });
      return true;
    }
    if (req.path === "catalog/products/search") { route.fulfill({ json: { items: [], total: 0, page: 0, size: 25 } }); return true; }
    if (req.path === "catalog/categories") { route.fulfill({ json: [] }); return true; }
    if (req.path === "catalog/sync") { route.fulfill({ json: { configured: false, source: "NETSIS", note: "Test", recentRuns: [] } }); return true; }
    return false;
  });
  await page.goto("/katalog-sagligi");
  await expect(page.getByRole("heading", { name: "Katalog sağlığı", level: 1 })).toBeVisible();
  const clean = page.locator("article", { has: page.getByRole("heading", { name: "Stoğu olmayan ürün" }) });
  await expect(clean.getByText("Sorun yok")).toBeVisible();
  // A rule with no findings offers no drill-down link.
  await expect(clean.getByRole("link")).toHaveCount(0);

  const issue = page.locator("article", { has: page.getByRole("heading", { name: "Görseli olmayan ürün" }) });
  await expect(issue.getByText("Önem: Yüksek")).toBeVisible();
  await expect(issue.getByRole("link", { name: "Ürünleri listele →" })).toHaveAttribute("href", "/urunler?publication=PUBLISHED&quality=MISSING_IMAGE");
  await issue.getByRole("link", { name: "Ürünleri listele →" }).click();

  await expect(page).toHaveURL(/\/urunler\?publication=PUBLISHED&quality=MISSING_IMAGE$/);
  await expect(page.getByLabel("Ürün kontrolü")).toHaveValue("MISSING_IMAGE");
  await expect.poll(() => api.requests.some((r) => r.path === "catalog/products/search" && /quality=MISSING_IMAGE/.test(r.search) && /publication=PUBLISHED/.test(r.search))).toBe(true);
});

// ---- /sistem-durumu and /bildirimler ----------------------------------------------------------------

function healthMock() {
  const state = { requeued: false };
  const handler: Handler = (req, route) => {
    if (req.path === "system-health" && req.method === "GET") {
      route.fulfill({ json: {
        overall: "warning", computedAt: TIME,
        checks: [{ key: "durable_jobs", title: "Kalıcı işler", status: "warning", metrics: { dead: state.requeued ? 0 : 1 }, message: "1 başarısız", href: "/sistem-durumu" }],
        deadItems: state.requeued ? [] : [{ kind: "durable-jobs", id: 3, label: "TEST_JOB", attempts: 5, lastError: "zaman aşımı", at: TIME }],
      } });
      return true;
    }
    if (req.method === "POST" && req.path === "system-health/durable-jobs/3/requeue") { state.requeued = true; route.fulfill({ json: { requeued: true, status: "READY" } }); return true; }
    return false;
  };
  return { state, handler };
}

test("system health requeues a dead item once and refreshes the list", async ({ page }) => {
  const mock = healthMock();
  const api = await boot(page, () => me(["ADMIN"]), mock.handler);
  await page.goto("/sistem-durumu");
  await expect(page.getByRole("heading", { name: "Sistem durumu", level: 1 })).toBeVisible();
  await expect(page.getByRole("cell", { name: "#3 · TEST_JOB" })).toBeVisible();
  await page.getByRole("button", { name: "Yeniden kuyruğa al" }).click();
  await expect.poll(() => api.find("POST", "system-health/durable-jobs/3/requeue").length).toBe(1);
  await expect(page.locator(".admin-alert[role=status]")).toContainText("Kayıt yeniden kuyruğa alındı.");
  await expect(page.getByText("Başarısız kayıt yok.")).toBeVisible();
  expect(api.find("POST", "system-health/durable-jobs/3/requeue")).toHaveLength(1);
});

test("system health hides requeue for non-admin staff and reports an already-settled item", async ({ page }) => {
  const mock = healthMock();
  await boot(page, () => me(["MANAGEMENT"]), mock.handler);
  await page.goto("/sistem-durumu");
  await expect(page.getByRole("cell", { name: "#3 · TEST_JOB" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Yeniden kuyruğa al" })).toHaveCount(0);
  await expect(page.getByText("Yeniden kuyruğa alma yalnız yöneticiler içindir.")).toBeVisible();
});

test("system health shows a requeue that changed nothing", async ({ page }) => {
  const api = await boot(page, () => me(["ADMIN"]), (req, route) => {
    if (req.path === "system-health" && req.method === "GET") {
      route.fulfill({ json: { overall: "warning", computedAt: TIME, checks: [], deadItems: [{ kind: "search-outbox", id: 8, label: "SKU 1", attempts: 2, lastError: null, at: TIME }] } });
      return true;
    }
    if (req.method === "POST" && req.path === "system-health/search-outbox/8/requeue") { route.fulfill({ json: { requeued: false, status: "READY" } }); return true; }
    return false;
  });
  await page.goto("/sistem-durumu");
  await page.getByRole("button", { name: "Yeniden kuyruğa al" }).click();
  await expect.poll(() => api.find("POST", "system-health/search-outbox/8/requeue").length).toBe(1);
  await expect(page.locator(".admin-alert[role=status]")).toContainText("zaten READY durumunda");
});

test("notifications with unknown delivery require an explicit decision", async ({ page }) => {
  let status = "UNKNOWN_DELIVERY";
  const api = await boot(page, () => me(["SUPPORT"]), (req, route) => {
    if (req.method === "GET" && req.path === "notifications") {
      route.fulfill({ json: [
        { id: 7, templateKey: "ORDER_PAID", recipientEmail: "customer@example.test", status, attempts: 1, sentAt: null, lastError: "delivery outcome unknown: provider step reached but not confirmed" },
        { id: 8, templateKey: "ORDER_PAID", recipientEmail: "other@example.test", status: "DEAD", attempts: 8, sentAt: null, lastError: "smtp" },
      ] });
      return true;
    }
    if (req.method === "POST" && req.path === "notifications/7/resolve-unknown") { status = "SENT"; route.fulfill({ json: {} }); return true; }
    return false;
  });
  const confirms: string[] = [];
  let accept = false;
  page.on("dialog", (dialog) => { confirms.push(dialog.message()); void (accept ? dialog.accept() : dialog.dismiss()); });
  await page.goto("/bildirimler");
  await expect(page.getByRole("cell", { name: "TESLİMAT BELİRSİZ" })).toBeVisible();
  // The plain retry action is not offered for the unknown row; only an explicit decision is.
  const unknownRow = page.getByRole("row", { name: /customer@example.test/ });
  await expect(unknownRow.getByRole("button", { name: "Yeniden dene" })).toHaveCount(0);

  // Dismissing the warning sends nothing.
  await unknownRow.getByRole("button", { name: "Yeniden gönder" }).click();
  await expect.poll(() => confirms.length).toBe(1);
  expect(confirms[0]).toContain("ikinci kez");
  expect(api.find("POST", "notifications/7/resolve-unknown")).toHaveLength(0);

  accept = true;
  await unknownRow.getByRole("button", { name: "Gönderildi say" }).click();
  await expect.poll(() => api.find("POST", "notifications/7/resolve-unknown").length).toBe(1);
  expect(api.find("POST", "notifications/7/resolve-unknown")[0].body).toEqual({ decision: "MARK_SENT" });
  await expect(page.getByRole("cell", { name: "SENT", exact: true })).toBeVisible();
  // The DEAD row keeps its ordinary retry button.
  await expect(page.getByRole("row", { name: /other@example.test/ }).getByRole("button", { name: "Yeniden dene" })).toBeVisible();
});
