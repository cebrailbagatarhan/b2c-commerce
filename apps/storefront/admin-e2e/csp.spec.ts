import { expect, test } from "@playwright/test";
import { watchCsp } from "./csp-guard";

// Content-Security-Policy of the staff panel (per-request nonce set in apps/admin/proxy.ts).
// Violation checks for the 2FA QR and the barcode canvas live in staff-two-factor.spec.ts and
// labels.spec.ts, which watch every test of those files.

const directive = (policy: string, name: string) =>
  policy.split(";").map((part) => part.trim()).find((part) => part.startsWith(`${name} `)) ?? "";

test("panel documents carry a strict nonce-based policy that changes on every request", async ({ request }) => {
  const first = await request.get("/");
  const second = await request.get("/");
  const policy = first.headers()["content-security-policy"];
  expect(policy, "enforcing header present (ADMIN_CSP_MODE not overridden)").toBeTruthy();
  const script = directive(policy, "script-src");
  expect(script).toMatch(/'nonce-[A-Za-z0-9+/=]{16,}'/);
  expect(script).toContain("'strict-dynamic'");
  expect(script).not.toContain("'unsafe-inline'");
  expect(script).not.toContain("'unsafe-eval'");
  expect(directive(policy, "frame-ancestors")).toBe("frame-ancestors 'self'");
  expect(directive(policy, "img-src")).toContain("data:");
  const nonce = (value: string) => /'nonce-([^']+)'/.exec(directive(value, "script-src"))?.[1];
  expect(nonce(second.headers()["content-security-policy"])).not.toBe(nonce(policy));
});

test("the sign-in screen hydrates and raises no violation under the policy", async ({ page }) => {
  const guard = await watchCsp(page);
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => route.fulfill({ status: 401, json: { error: "Oturum yok." } }));
  await page.goto("/");
  await expect(page.getByLabel("E-posta")).toBeVisible();
  await page.getByLabel("E-posta").fill("kisi@example.test");
  await expect(page.getByLabel("E-posta")).toHaveValue("kisi@example.test");
  await page.waitForLoadState("networkidle");
  expect(guard.violations()).toEqual([]);
});
