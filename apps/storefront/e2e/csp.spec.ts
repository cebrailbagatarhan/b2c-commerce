import { expect, test, type Page } from "@playwright/test";
import { watchCsp } from "./csp-guard";

// Content-Security-Policy of the storefront (per-request nonce set in proxy.ts): the header shape,
// a fresh nonce per request, every inline script carrying it, and no violations on key pages.

const pages = [
  "/",
  "/kategori/kirtasiye",
  "/urun/daily-grid-defter",
  "/arama?q=defter",
  "/sepet",
  "/hesap/giris",
  "/siparis-takip",
  "/yardim",
  "/karsilastir",
];

async function signedOut(page: Page) {
  await page.route("**/api/account/favorites", (route) => route.fulfill({ json: [] }));
  await page.route("**/api/account/**", (route) => route.fulfill({ status: 401, json: { error: "Giriş gerekli." } }));
}

const directive = (policy: string, name: string) =>
  policy.split(";").map((part) => part.trim()).find((part) => part.startsWith(`${name} `)) ?? "";

test("storefront documents carry a strict nonce-based policy that changes on every request", async ({ request }) => {
  const first = await request.get("/");
  const second = await request.get("/");
  const policy = first.headers()["content-security-policy"];
  expect(policy, "enforcing header present (STOREFRONT_CSP_MODE not overridden)").toBeTruthy();
  const script = directive(policy, "script-src");
  expect(script).toMatch(/'nonce-[A-Za-z0-9+/=]{16,}'/);
  expect(script).toContain("'strict-dynamic'");
  expect(script).not.toContain("'unsafe-inline'");
  expect(script).not.toContain("'unsafe-eval'");
  expect(directive(policy, "frame-ancestors")).toBe("frame-ancestors 'self'");
  expect(directive(policy, "object-src")).toBe("object-src 'none'");
  expect(directive(policy, "base-uri")).toBe("base-uri 'self'");
  expect(directive(policy, "connect-src")).toContain("'self'");
  const nonce = (value: string) => /'nonce-([^']+)'/.exec(directive(value, "script-src"))?.[1];
  expect(nonce(second.headers()["content-security-policy"])).not.toBe(nonce(policy));
});

for (const path of pages) {
  test(`storefront ${path} runs under the policy without violations`, async ({ page }) => {
    const guard = await watchCsp(page);
    await signedOut(page);
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 }).first()).toBeVisible();
    // Every executable inline script carries the request nonce; JSON-LD is data, not code.
    const unmarked = await page.evaluate(() =>
      [...document.querySelectorAll("script:not([src]):not([type='application/ld+json'])")]
        .filter((script) => !(script as HTMLScriptElement).nonce).length);
    expect(unmarked).toBe(0);
    await page.waitForLoadState("networkidle");
    expect(guard.violations()).toEqual([]);
  });
}

test("storefront product page keeps any JSON-LD and hydrates under the policy", async ({ page }) => {
  const guard = await watchCsp(page);
  await signedOut(page);
  await page.goto("/urun/daily-grid-defter");
  // Product JSON-LD is emitted for API-backed catalogs only (CI job "catalog-integration").
  const blocks = await page.locator("script[type='application/ld+json']").allTextContents();
  if (process.env.STOREFRONT_CATALOG_SOURCE === "api") expect(blocks.length).toBeGreaterThan(0);
  for (const block of blocks) expect(JSON.parse(block)["@type"]).toBeTruthy();
  // Client-side behaviour proves the nonce-stamped bundles executed.
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await expect(page.getByRole("button", { name: "Hesap oluştur" })).toBeVisible();
  expect(guard.violations()).toEqual([]);
});
