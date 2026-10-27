import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const account = { id: 1, email: "ayse@example.test", emailVerified: true, fullName: "Ayşe Test", phone: null, version: 3 };

async function mockAccountApi(page: Page, pending: { value: boolean }, requests: { method: string; path: string; body: unknown }[]) {
  await page.route("**/api/account/**", async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.replace("/api/account/", "");
    if (path === "csrf") return route.fulfill({ json: { token: "test-only" } });
    if (path === "me") return route.fulfill({ json: account });
    if (path === "email-change" && request.method() === "GET") {
      return route.fulfill({ json: pending.value
        ? { pending: true, newEmailMasked: "y***@example.test", expiresAt: "2026-10-20T10:00:00Z" }
        : { pending: false } });
    }
    if (request.method() !== "GET") {
      requests.push({ method: request.method(), path, body: request.postDataJSON?.() ?? null });
      if (path === "email-change" && request.method() === "POST") {
        pending.value = true;
        return route.fulfill({ status: 202, json: { accepted: true, expiresAt: "2026-10-20T10:00:00Z" } });
      }
      if (path === "email-change" && request.method() === "DELETE") {
        pending.value = false;
        return route.fulfill({ status: 204 });
      }
      return route.fulfill({ status: 204 });
    }
    if (path === "sessions") return route.fulfill({ json: [] });
    return route.fulfill({ json: [] });
  });
}

test("account security: e-mail change form asks for the password, shows the pending change and can cancel it", async ({ page }) => {
  const pending = { value: false };
  const requests: { method: string; path: string; body: unknown }[] = [];
  await mockAccountApi(page, pending, requests);
  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/hesabim");

  const security = page.getByRole("region", { name: "Güvenlik ve kişisel veriler" });
  const form = security.locator("form", { has: page.getByRole("heading", { name: "E-posta adresini değiştir" }) });
  await expect(form).toBeVisible();
  await form.getByLabel("Yeni giriş adresin").fill("yeni@example.test");
  await form.getByLabel("Onay için mevcut şifren").fill("StrongPass-123");
  await form.getByRole("button", { name: "Değişiklik iste" }).click();

  await expect(form.getByRole("status").filter({ hasText: "İsteğin alındı" })).toBeVisible();
  await expect(form).toContainText("y***@example.test adresine değişiklik bekliyor");
  expect(requests.find((r) => r.path === "email-change" && r.method === "POST")?.body)
    .toEqual({ currentPassword: "StrongPass-123", newEmail: "yeni@example.test" });
  // The raw address of the request is never echoed back by the page.
  await expect(form).not.toContainText("yeni@example.test");

  await form.getByRole("button", { name: "Bekleyeni iptal et" }).click();
  await expect(form.getByRole("button", { name: "Bekleyeni iptal et" })).toHaveCount(0);
  expect(requests.some((r) => r.path === "email-change" && r.method === "DELETE")).toBe(true);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
});

test("confirmation link needs an explicit click and posts the token", async ({ page }) => {
  const requests: { method: string; path: string; body: unknown }[] = [];
  await mockAccountApi(page, { value: false }, requests);
  await page.goto("/hesap/eposta-dogrula?token=" + "a".repeat(43));
  await expect(page.getByRole("heading", { name: "Yeni e-posta adresini onayla" })).toBeVisible();
  expect(requests).toHaveLength(0);

  await page.getByRole("button", { name: "Değişikliği onayla" }).click();
  await expect(page.getByRole("heading", { name: "Giriş adresin değişti" })).toBeVisible();
  expect(requests).toEqual([{ method: "POST", path: "email-change/confirm", body: { token: "a".repeat(43) } }]);
});

test("cancel link and invalid link states", async ({ page }) => {
  await page.route("**/api/account/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/account/email-change/cancel", (route) => route.fulfill({ status: 400, json: { error: "Bağlantı geçersiz, kullanılmış veya süresi dolmuş." } }));
  await page.goto("/hesap/eposta-iptal?token=" + "b".repeat(43));
  await page.getByRole("button", { name: "Değişikliği iptal et" }).click();
  await expect(page.locator("main").getByRole("alert")).toContainText("Bağlantı geçersiz");

  await page.goto("/hesap/eposta-dogrula");
  await expect(page.locator("main").getByRole("alert")).toContainText("Bağlantı eksik");
  await expect(page.getByRole("button", { name: "Değişikliği onayla" })).toHaveCount(0);
});

test("undo link needs an explicit click, posts the token and tells the customer to reset the password", async ({ page }) => {
  const requests: { method: string; path: string; body: unknown }[] = [];
  await mockAccountApi(page, { value: false }, requests);
  await page.goto("/hesap/eposta-geri-al?token=" + "c".repeat(43));
  await expect(page.getByRole("heading", { name: "E-posta değişikliğini geri al" })).toBeVisible();
  expect(requests).toHaveLength(0);

  await page.getByRole("button", { name: "Değişikliği geri al" }).click();
  await expect(page.getByRole("heading", { name: "E-posta değişikliği geri alındı" })).toBeVisible();
  await expect(page.locator("main")).toContainText("eski parolan geçersiz kılındı");
  expect(requests).toEqual([{ method: "POST", path: "email-change/undo", body: { token: "c".repeat(43) } }]);
});

test("expired or reused undo link shows the generic error", async ({ page }) => {
  await page.route("**/api/account/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/account/email-change/undo", (route) => route.fulfill({ status: 400, json: { error: "Bağlantı geçersiz, kullanılmış veya süresi dolmuş." } }));
  await page.goto("/hesap/eposta-geri-al?token=" + "d".repeat(43));
  await page.getByRole("button", { name: "Değişikliği geri al" }).click();
  await expect(page.locator("main").getByRole("alert")).toContainText("Bağlantı geçersiz");

  await page.goto("/hesap/eposta-geri-al");
  await expect(page.locator("main").getByRole("alert")).toContainText("Bağlantı eksik");
  await expect(page.getByRole("button", { name: "Değişikliği geri al" })).toHaveCount(0);
});
