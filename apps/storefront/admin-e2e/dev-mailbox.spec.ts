import { brand } from "@29harf/ui/brand";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const messages = [
  { id: 2, receivedAt: "2026-10-14T10:05:00Z", recipientMasked: "b***@example.test", subject: `${brand.name} parola yenileme`, body: "Parolanı yenilemek için bağlantıyı aç:\n\nhttps://shop.example.test/hesap/parola-yenile?token=abc" },
  { id: 1, receivedAt: "2026-10-14T10:00:00Z", recipientMasked: "a***@example.test", subject: `${brand.name} e-posta doğrulama`, body: "Doğrulama bağlantısı" },
];

async function mock(page: Page, role: string, devMailbox: "on" | "off") {
  const requests: string[] = [];
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    requests.push(path + url.search);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles: [role] } });
    if (path === "dev-mailbox") {
      return devMailbox === "on"
        ? route.fulfill({ json: messages })
        : route.fulfill({ status: 404, json: { error: "Not found" } });
    }
    return route.fulfill({ json: {} });
  });
  return requests;
}

test("dev mailbox lists rendered mails with masked recipients (ADMIN)", async ({ page }) => {
  const requests = await mock(page, "ADMIN", "on");
  await page.setViewportSize({ width: 390, height: 900 });
  await page.goto("/gelistirme-posta");
  await expect(page.getByRole("heading", { name: "Geliştirme posta kutusu", level: 1 })).toBeVisible();
  const first = page.locator("summary", { hasText: "parola yenileme" });
  await expect(first).toContainText("b***@example.test");
  await first.click();
  await expect(page.locator("pre").first()).toContainText("/hesap/parola-yenile?token=abc");
  await expect(page.locator("main")).not.toContainText("@example.test>");
  expect(requests.filter((r) => r.startsWith("dev-mailbox"))).toEqual(["dev-mailbox?limit=50"]);
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
});

test("dev mailbox explains that it is off when the backend does not expose it", async ({ page }) => {
  await mock(page, "ADMIN", "off");
  await page.goto("/gelistirme-posta");
  await expect(page.getByRole("status")).toContainText("Bu özellik kapalı");
});

test("dev mailbox is not offered to non-admin roles", async ({ page }) => {
  const requests = await mock(page, "SUPPORT", "on");
  await page.setViewportSize({ width: 1440, height: 900 });
  await page.goto("/bildirimler");
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" }).locator('a[href="/gelistirme-posta"]')).toHaveCount(0);
  requests.length = 0;
  await page.goto("/gelistirme-posta");
  await expect(page.getByText("Bu bölüm için farklı bir personel yetkisi gerekiyor.")).toBeVisible();
  expect(requests.filter((r) => r.startsWith("dev-mailbox"))).toEqual([]);
});
