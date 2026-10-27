import { brand } from "@29harf/ui/brand";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page, type Route } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation (QR / barcode drawing included).
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Staff two-factor screens against isolated mock responses (no backend, no real secrets or sessions).
// The codes and secrets below are fixtures; they do not belong to any real account.
type Req = { method: string; path: string; body: unknown };
const TIME = "2026-10-03T08:00:00Z";
const SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
const ISSUER = encodeURIComponent(brand.name);
const URI = `otpauth://totp/${ISSUER}:admin%40example.test?secret=${SECRET}&issuer=${ISSUER}&algorithm=SHA1&digits=6&period=30`;
const RECOVERY = Array.from({ length: 10 }, (_, i) => `ABCD${i}-EFGH${i}`);
const staff = (extra: Record<string, unknown> = {}) => ({ id: 1, email: "admin@example.test", roles: ["ADMIN"], ...extra });

async function boot(page: Page, handler: (req: Req, route: Route) => boolean | Promise<boolean>) {
  const requests: Req[] = [];
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const path = new URL(route.request().url()).pathname.slice("/api/admin/".length);
    const method = route.request().method();
    const req: Req = { method, path, body: method === "GET" ? undefined : route.request().postDataJSON() };
    requests.push(req);
    if (await handler(req, route)) return;
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
  return { requests, find: (method: string, path: string) => requests.filter((r) => r.method === method && r.path === path) };
}

const noOverflow = async (page: Page) =>
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(await page.evaluate(() => window.innerWidth));

test("sign-in asks for the second step, rejects a wrong code and signs in with a good one", async ({ page }) => {
  let signedIn = false;
  const api = await boot(page, (req, route) => {
    if (req.path === "auth/me") { route.fulfill(signedIn ? { json: staff() } : { status: 401, json: { error: "Oturum yok." } }); return true; }
    if (req.path === "auth/login") { route.fulfill({ json: { twoFactorRequired: true, challenge: "c".repeat(43) } }); return true; }
    if (req.path === "auth/login/2fa") {
      const body = req.body as { code: string };
      if (body.code !== "123456") { route.fulfill({ status: 400, json: { error: "Doğrulama kodu hatalı veya süresi geçmiş." } }); return true; }
      signedIn = true;
      route.fulfill({ json: staff() });
      return true;
    }
    if (req.path === "overview") { route.fulfill({ json: { membersTotal: 0, membersVerified: 0, activeMembers7d: 0, logins7d: 0, paidOrders7d: 0, revenue7d: 0, paidOrders30d: 0, revenue30d: 0 } }); return true; }
    if (req.path === "work-queue") { route.fulfill({ json: { computedAt: TIME, groups: [] } }); return true; }
    return false;
  });
  await page.setViewportSize({ width: 320, height: 800 });
  await page.goto("/");
  await page.getByLabel("Personel e-posta").fill("admin@example.test");
  await page.getByLabel("Parola").fill("Parola-Fixture-1");
  await page.getByRole("button", { name: "Personel girişi" }).click();

  await expect(page.getByRole("heading", { name: "İki adımlı doğrulama", level: 1 })).toBeVisible();
  await expect(page.getByLabel("Doğrulama kodu veya kurtarma kodu")).toBeFocused();
  await noOverflow(page);
  expect(api.find("POST", "auth/login")[0].body).toEqual({ email: "admin@example.test", password: "Parola-Fixture-1" });
  // The password field is gone from the DOM and the submit stays disabled for an incomplete code.
  await expect(page.getByRole("button", { name: "Doğrula" })).toBeDisabled();

  await page.getByLabel("Doğrulama kodu veya kurtarma kodu").fill("000000");
  await page.getByRole("button", { name: "Doğrula" }).click();
  await expect(page.locator(".admin-alert[role=alert]")).toContainText("Doğrulama kodu hatalı");
  await expect(page.getByLabel("Doğrulama kodu veya kurtarma kodu")).toHaveValue("");

  await page.getByLabel("Doğrulama kodu veya kurtarma kodu").fill("123456");
  await page.getByRole("button", { name: "Doğrula" }).click();
  await expect(page.getByRole("heading", { name: "Üye ve satış görünümü" })).toBeVisible();
  expect(api.find("POST", "auth/login/2fa").map((r) => r.body)).toEqual([
    { challenge: "c".repeat(43), code: "000000" },
    { challenge: "c".repeat(43), code: "123456" },
  ]);
});

test("an expired ticket sends the person back to the password step with the server message", async ({ page }) => {
  await boot(page, (req, route) => {
    if (req.path === "auth/me") { route.fulfill({ status: 401, json: { error: "Oturum yok." } }); return true; }
    if (req.path === "auth/login") { route.fulfill({ json: { twoFactorRequired: true, challenge: "d".repeat(43) } }); return true; }
    if (req.path === "auth/login/2fa") { route.fulfill({ status: 410, json: { error: "Doğrulama süresi doldu. Parolanızla yeniden giriş yapın." } }); return true; }
    return false;
  });
  await page.goto("/");
  await page.getByLabel("Personel e-posta").fill("admin@example.test");
  await page.getByLabel("Parola").fill("Parola-Fixture-1");
  await page.getByRole("button", { name: "Personel girişi" }).click();
  await page.getByLabel("Doğrulama kodu veya kurtarma kodu").fill("ABCDE-FGHJK");
  await page.getByRole("button", { name: "Doğrula" }).click();
  await expect(page.getByRole("heading", { name: "Operasyon merkezi" })).toBeVisible();
  await expect(page.locator(".admin-alert[role=alert]")).toContainText("Parolanızla yeniden giriş yapın");
});

for (const width of [320, 1280]) {
  test(`enrolment shows a QR code and key, confirms with a code and shows the recovery codes once at ${width}px`, async ({ page }) => {
    let enabled = false;
    const api = await boot(page, (req, route) => {
      if (req.path === "auth/me") { route.fulfill({ json: staff({ twoFactorEnabled: enabled }) }); return true; }
      if (req.path === "auth/2fa" && req.method === "GET") {
        route.fulfill({ json: { available: true, enabled, pendingEnrolment: false, required: false, recoveryCodesRemaining: enabled ? 10 : 0, enabledAt: enabled ? TIME : null } });
        return true;
      }
      if (req.path === "auth/2fa/enroll/start") {
        if ((req.body as { password: string }).password !== "Parola-Fixture-1") { route.fulfill({ status: 400, json: { error: "Mevcut parola hatalı." } }); return true; }
        route.fulfill({ json: { secret: SECRET, otpauthUri: URI, issuer: brand.name, account: "admin@example.test" } });
        return true;
      }
      if (req.path === "auth/2fa/enroll/confirm") {
        if ((req.body as { code: string }).code.replace(/\s/g, "") !== "123456") { route.fulfill({ status: 400, json: { error: "Doğrulama kodu hatalı veya süresi geçmiş." } }); return true; }
        enabled = true;
        route.fulfill({ json: { recoveryCodes: RECOVERY } });
        return true;
      }
      return false;
    });
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/guvenlik");
    await expect(page.getByRole("heading", { name: "Hesap güvenliği", level: 1 })).toBeVisible();
    await expect(page.getByRole("heading", { name: "İki adımlı doğrulama kapalı" })).toBeVisible();

    await page.getByLabel("Mevcut parolanız").fill("yanlis-parola-1");
    await page.getByRole("button", { name: "Kurulumu başlat" }).click();
    await expect(page.locator(".admin-alert[role=alert]")).toContainText("Mevcut parola hatalı");
    await page.getByLabel("Mevcut parolanız").fill("Parola-Fixture-1");
    await page.getByRole("button", { name: "Kurulumu başlat" }).click();

    // The QR code is drawn in the browser from the otpauth URI; the key is offered for manual entry.
    const qr = page.getByRole("img", { name: /QR kodu/ });
    await expect(qr).toBeVisible();
    await expect(qr).toHaveAttribute("src", /^data:image\/svg\+xml/);
    const box = await qr.boundingBox();
    expect(box && box.width > 100 && box.height > 100).toBeTruthy();
    await expect(page.getByText("GEZD GNBV GY3T QOJQ GEZD GNBV GY3T QOJQ")).toBeVisible();
    await expect(page.getByLabel("Uygulamadaki 6 haneli kod")).toBeFocused();
    await noOverflow(page);
    // The password is not kept in the page once the secret is shown.
    await expect(page.locator("input[type=password]")).toHaveCount(0);

    await page.getByLabel("Uygulamadaki 6 haneli kod").fill("111111");
    await page.getByRole("button", { name: "Doğrula ve etkinleştir" }).click();
    await expect(page.locator(".admin-alert[role=alert]")).toContainText("Doğrulama kodu hatalı");
    await page.getByLabel("Uygulamadaki 6 haneli kod").fill("123 456");
    await page.getByRole("button", { name: "Doğrula ve etkinleştir" }).click();

    await expect(page.getByRole("heading", { name: "Kurtarma kodlarınız" })).toBeFocused();
    await expect(page.getByRole("list", { name: "Kurtarma kodları" }).getByRole("listitem")).toHaveCount(10);
    await expect(page.getByText("ABCD0-EFGH0")).toBeVisible();
    await noOverflow(page);
    const done = page.getByRole("button", { name: "Tamam" });
    await expect(done).toBeDisabled();
    await page.getByLabel("Kurtarma kodlarını güvenli bir yere kaydettim.").check();
    await done.click();

    await expect(page.getByRole("heading", { name: "İki adımlı doğrulama açık" })).toBeVisible();
    // Codes are gone from the page after confirmation.
    await expect(page.getByText("ABCD0-EFGH0")).toHaveCount(0);
    expect(api.find("POST", "auth/2fa/enroll/confirm").at(-1)?.body).toEqual({ code: "123 456" });
    await noOverflow(page);
  });
}

test("a role that requires 2FA sees only the enrolment screen until it is set up", async ({ page }) => {
  let required = true;
  await boot(page, (req, route) => {
    if (req.path === "auth/me") { route.fulfill({ json: staff({ twoFactorEnabled: !required, twoFactorEnrolmentRequired: required }) }); return true; }
    if (req.path === "auth/2fa" && req.method === "GET") {
      route.fulfill({ json: { available: true, enabled: !required, pendingEnrolment: false, required: true, recoveryCodesRemaining: required ? 0 : 10, enabledAt: required ? null : TIME } });
      return true;
    }
    if (req.path === "auth/2fa/enroll/start") { route.fulfill({ json: { secret: SECRET, otpauthUri: URI, issuer: brand.name, account: "admin@example.test" } }); return true; }
    if (req.path === "auth/2fa/enroll/confirm") { route.fulfill({ json: { recoveryCodes: RECOVERY } }); return true; }
    if (req.path === "overview") { route.fulfill({ json: { membersTotal: 0, membersVerified: 0, activeMembers7d: 0, logins7d: 0, paidOrders7d: 0, revenue7d: 0, paidOrders30d: 0, revenue30d: 0 } }); return true; }
    if (req.path === "work-queue") { route.fulfill({ json: { computedAt: TIME, groups: [] } }); return true; }
    return false;
  });
  await page.setViewportSize({ width: 320, height: 900 });
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "İki adımlı doğrulamayı kurun" })).toBeVisible();
  await expect(page.getByText("Rolünüz için iki adımlı doğrulama zorunludur")).toBeVisible();
  await expect(page.getByRole("navigation", { name: "Yönetim bölümleri" })).toHaveCount(0);
  await noOverflow(page);

  await page.getByLabel("Mevcut parolanız").fill("Parola-Fixture-1");
  await page.getByRole("button", { name: "Kurulumu başlat" }).click();
  await page.getByLabel("Uygulamadaki 6 haneli kod").fill("123456");
  await page.getByRole("button", { name: "Doğrula ve etkinleştir" }).click();
  await page.getByLabel("Kurtarma kodlarını güvenli bir yere kaydettim.").check();
  required = false;
  await page.getByRole("button", { name: "Tamam" }).click();
  await expect(page.getByRole("heading", { name: "Üye ve satış görünümü" })).toBeVisible();
});

test("an enrolled member can renew recovery codes, but cannot disable a required factor", async ({ page }) => {
  const api = await boot(page, (req, route) => {
    if (req.path === "auth/me") { route.fulfill({ json: staff({ twoFactorEnabled: true }) }); return true; }
    if (req.path === "auth/2fa" && req.method === "GET") {
      route.fulfill({ json: { available: true, enabled: true, pendingEnrolment: false, required: true, recoveryCodesRemaining: 2, enabledAt: TIME } });
      return true;
    }
    if (req.path === "auth/2fa/recovery-codes") { route.fulfill({ json: { recoveryCodes: RECOVERY } }); return true; }
    return false;
  });
  await page.setViewportSize({ width: 320, height: 900 });
  await page.goto("/guvenlik");
  await expect(page.getByText("azaldı, yenilemeniz önerilir")).toBeVisible();
  await expect(page.getByRole("button", { name: "İki adımlı doğrulamayı kapat" })).toHaveCount(0);
  await expect(page.getByText("Rolünüz için zorunlu olduğundan kapatılamaz")).toBeVisible();
  await page.getByRole("button", { name: "Kurtarma kodlarını yenile" }).click();
  await page.getByLabel("Mevcut parolanız").fill("Parola-Fixture-1");
  await page.getByLabel("Uygulamadaki 6 haneli kod").fill("123456");
  await page.getByRole("button", { name: "Yeni kodlar üret" }).click();
  await expect(page.getByRole("list", { name: "Kurtarma kodları" }).getByRole("listitem")).toHaveCount(10);
  expect(api.find("POST", "auth/2fa/recovery-codes")[0].body).toEqual({ password: "Parola-Fixture-1", code: "123456" });
  await noOverflow(page);
});

test("an optional factor can be disabled with password and code", async ({ page }) => {
  let enabled = true;
  const api = await boot(page, (req, route) => {
    if (req.path === "auth/me") { route.fulfill({ json: staff({ twoFactorEnabled: enabled }) }); return true; }
    if (req.path === "auth/2fa" && req.method === "GET") {
      route.fulfill({ json: { available: true, enabled, pendingEnrolment: false, required: false, recoveryCodesRemaining: 10, enabledAt: enabled ? TIME : null } });
      return true;
    }
    if (req.path === "auth/2fa/disable") { enabled = false; route.fulfill({ status: 204 }); return true; }
    return false;
  });
  await page.goto("/guvenlik");
  await page.getByRole("button", { name: "İki adımlı doğrulamayı kapat" }).click();
  await page.getByLabel("Mevcut parolanız").fill("Parola-Fixture-1");
  await page.getByLabel("6 haneli kod veya kurtarma kodu").fill("123456");
  await page.getByRole("button", { name: "Kapat", exact: true }).click();
  await expect(page.getByRole("heading", { name: "İki adımlı doğrulama kapalı" })).toBeVisible();
  await expect(page.getByRole("status").filter({ hasText: "kapatıldı" })).toBeVisible();
  expect(api.find("POST", "auth/2fa/disable")[0].body).toEqual({ password: "Parola-Fixture-1", code: "123456" });
});

test("staff list shows the 2FA status and an admin can reset it from the detail page", async ({ page }) => {
  let member = { id: 2, email: "depo@example.test", displayName: "Depo Personeli", status: "ACTIVE", roles: ["WAREHOUSE"], mustChangePassword: false, twoFactorEnabled: true, twoFactorRequired: false, version: 1, createdAt: TIME, updatedAt: TIME };
  const other = { ...member, id: 3, email: "destek@example.test", roles: ["SUPPORT"], twoFactorEnabled: false, twoFactorRequired: true };
  const api = await boot(page, (req, route) => {
    if (req.path === "auth/me") { route.fulfill({ json: staff({ twoFactorEnabled: true }) }); return true; }
    if (req.path === "staff") { route.fulfill({ json: { items: [member, other], page: 0, size: 25, total: 2 } }); return true; }
    if (req.path === "staff/2" && req.method === "GET") { route.fulfill({ json: member }); return true; }
    if (req.path === "staff/2/reset-2fa") { member = { ...member, twoFactorEnabled: false }; route.fulfill({ json: member }); return true; }
    return false;
  });
  await page.setViewportSize({ width: 320, height: 900 });
  await page.goto("/personel");
  await expect(page.getByRole("columnheader", { name: "2FA" })).toBeVisible();
  await expect(page.getByRole("row", { name: /depo@example.test/ })).toContainText("Açık");
  await expect(page.getByRole("row", { name: /destek@example.test/ })).toContainText("Kurulmadı (zorunlu)");

  await page.goto("/personel/2");
  await expect(page.getByRole("row", { name: /İki adımlı doğrulama/ })).toContainText("Açık");
  page.once("dialog", (dialog) => { void dialog.accept(); });
  const reset = page.getByRole("button", { name: "İki adımlı doğrulamayı sıfırla" });
  await expect(reset).toBeVisible();
  await noOverflow(page);
  await reset.click();
  await expect(page.getByText("İki adımlı doğrulama sıfırlandı; kişinin oturumları sonlandırıldı.")).toBeVisible();
  await expect(page.getByRole("button", { name: "İki adımlı doğrulamayı sıfırla" })).toHaveCount(0);
  expect(api.find("POST", "staff/2/reset-2fa")).toHaveLength(1);
});

test("two-factor screens have no serious accessibility violations", async ({ page }) => {
  await boot(page, (req, route) => {
    if (req.path === "auth/me") { route.fulfill({ json: staff({ twoFactorEnabled: false }) }); return true; }
    if (req.path === "auth/2fa" && req.method === "GET") {
      route.fulfill({ json: { available: true, enabled: false, pendingEnrolment: false, required: false, recoveryCodesRemaining: 0, enabledAt: null } });
      return true;
    }
    if (req.path === "auth/2fa/enroll/start") { route.fulfill({ json: { secret: SECRET, otpauthUri: URI, issuer: brand.name, account: "admin@example.test" } }); return true; }
    if (req.path === "auth/2fa/enroll/confirm") { route.fulfill({ json: { recoveryCodes: RECOVERY } }); return true; }
    return false;
  });
  const scan = async () => {
    const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    expect(results.violations.filter((v) => v.impact === "serious" || v.impact === "critical").map((v) => `${v.id}: ${v.nodes[0]?.html}`)).toEqual([]);
  };
  await page.goto("/guvenlik");
  await expect(page.getByRole("heading", { name: "İki adımlı doğrulama kapalı" })).toBeVisible();
  await scan();
  await page.getByLabel("Mevcut parolanız").fill("Parola-Fixture-1");
  await page.getByRole("button", { name: "Kurulumu başlat" }).click();
  await expect(page.getByRole("img", { name: /QR kodu/ })).toBeVisible();
  await scan();
  await page.getByLabel("Uygulamadaki 6 haneli kod").fill("123456");
  await page.getByRole("button", { name: "Doğrula ve etkinleştir" }).click();
  await expect(page.getByRole("heading", { name: "Kurtarma kodlarınız" })).toBeVisible();
  await scan();
});
