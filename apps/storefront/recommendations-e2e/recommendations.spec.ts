import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";

// Fixture storefront + mock catalog API (see mock-api.mjs). No backend, no credentials.

const KEY = "29harf:recently-viewed:v1";

async function noOverflow(page: Page, width: number) {
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
}

for (const width of [320, 1440]) {
  test(`also-bought shelf renders ratings and fits at ${width}px`, async ({ page }) => {
    const errors: string[] = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/urun/studio-kablosuz-kulaklik");
    const shelf = page.getByTestId("also-bought");
    await expect(shelf.getByRole("heading", { name: "Bunu alanlar bunları da aldı", level: 2 })).toBeVisible();
    await expect(shelf.getByRole("link", { name: /Daily Grid Spiralli Defter/ }).first()).toBeVisible();
    await expect(shelf.getByText(/Çok uzun adlı/)).toBeVisible();
    await expect(shelf.getByText("4,5 (12)")).toBeVisible();
    await expect(shelf.getByText("5,0 (3)")).toBeVisible();
    await noOverflow(page, width);
    // Every card stays inside the viewport (long names wrap instead of overflowing).
    const outside = await page.evaluate((w) => [...document.querySelectorAll('[data-testid="also-bought"] *')]
      .filter((el) => el.getBoundingClientRect().right > w + 1).length, width);
    expect(outside).toBe(0);
    expect(errors).toEqual([]);
    await page.screenshot({ path: `test-results/recommendations/also-bought-${width}.png`, fullPage: true });
  });
}

test("ratings are in the server-rendered HTML, before any script runs", async ({ request }) => {
  const response = await request.get("/urun/studio-kablosuz-kulaklik");
  expect(response.ok()).toBe(true);
  const html = await response.text();
  expect(html).toContain("Bunu alanlar bunları da aldı");
  expect(html).toContain("Daily Grid Spiralli Defter");
  expect(html).toMatch(/4,5 \(12\)/);
  expect(html).toMatch(/5,0 \(3\)/);
});

test("with too little data the shelf is not rendered at all (no filler)", async ({ page, request }) => {
  // One co-purchased product is below the minimum shelf size; another product has no data.
  for (const slug of ["compact-tr-klavye", "soft-light-masa-lambasi"]) {
    const html = await (await request.get(`/urun/${slug}`)).text();
    expect(html).not.toContain("Bunu alanlar bunları da aldı");
    await page.goto(`/urun/${slug}`);
    await expect(page.getByTestId("also-bought")).toHaveCount(0);
    await expect(page.getByRole("heading", { name: "Bunu alanlar bunları da aldı" })).toHaveCount(0);
  }
});

test("recently viewed: stored locally, looked up by slug only, capped at 20 and clearable", async ({ page, context }) => {
  const lookups: string[] = [];
  const unexpected: string[] = [];
  page.on("request", (request) => {
    const url = new URL(request.url());
    if (!url.pathname.startsWith("/api/")) return;
    if (url.pathname === "/api/v1/catalog/products" && url.searchParams.has("slugs")) {
      expect(request.method()).toBe("GET");
      expect(request.postData()).toBeNull();
      lookups.push(url.searchParams.get("slugs") ?? "");
    } else if (/recent|history|track/i.test(url.pathname)) {
      unexpected.push(url.pathname);
    }
  });

  await page.goto("/");
  await expect(page.getByRole("heading", { name: "Son baktıkların" })).toHaveCount(0);

  // 25 stored slugs (5 of them real mock products): reading trims to 20, and the rail asks for slugs only.
  await page.evaluate((key) => {
    const real = ["daily-grid-defter", "kalem-seti", "uzun-adli-urun", "soft-light-masa-lambasi", "compact-tr-klavye"];
    const filler = Array.from({ length: 20 }, (_, i) => `eski-urun-${i}`);
    localStorage.setItem(key, JSON.stringify([...real, ...filler]));
  }, KEY);
  await page.reload();
  const rail = page.getByRole("region", { name: "Son baktıkların" });
  await expect(rail.getByRole("link")).toHaveCount(5); // the filler slugs are unknown to the API and drop out
  expect(lookups.at(-1)!.split(",").length).toBe(20);
  expect(lookups.at(-1)).toMatch(/^daily-grid-defter,kalem-seti,/);
  await expect(rail.getByText("Kalem Seti 12 Renk")).toBeVisible();

  // Stale entries were forgotten; only slugs are stored, no cookie carries them.
  const stored = JSON.parse(await page.evaluate((key) => localStorage.getItem(key) ?? "[]", KEY));
  expect(stored).toEqual(["daily-grid-defter", "kalem-seti", "uzun-adli-urun", "soft-light-masa-lambasi", "compact-tr-klavye"]);
  expect((await context.cookies()).filter((cookie) => cookie.value.includes("kalem-seti"))).toEqual([]);

  // "Temizle" empties the rail and removes the storage key.
  await rail.getByRole("button", { name: "Son baktıklarım listesini temizle" }).click();
  await expect(rail).toHaveCount(0);
  expect(await page.evaluate((key) => localStorage.getItem(key), KEY)).toBeNull();
  await page.reload();
  await expect(page.getByRole("heading", { name: "Son baktıkların" })).toHaveCount(0);
  expect(unexpected).toEqual([]);
});

test("viewing a product page records its slug (max 20) and shows earlier ones on the product page", async ({ page }) => {
  await page.goto("/urun/studio-kablosuz-kulaklik");
  await page.evaluate((key) => {
    const old = Array.from({ length: 25 }, (_, i) => `eski-${i}`);
    localStorage.setItem(key, JSON.stringify(["daily-grid-defter", ...old]));
  }, KEY);
  await page.goto("/urun/soft-light-masa-lambasi");
  // Recording happens in an effect after hydration, which can land just after the load event.
  await expect.poll(() => page.evaluate((key) => (JSON.parse(localStorage.getItem(key) ?? "[]") as string[])[0], KEY)).toBe("soft-light-masa-lambasi");
  const stored = JSON.parse(await page.evaluate((key) => localStorage.getItem(key) ?? "[]", KEY)) as string[];
  expect(stored.length).toBeLessThanOrEqual(20);
  expect(stored[0]).toBe("soft-light-masa-lambasi");
  const rail = page.getByRole("region", { name: "Son baktıkların" });
  await expect(rail.getByText("Daily Grid Spiralli Defter")).toBeVisible();
  // The product on screen is not offered to itself.
  await expect(rail.getByText("Soft Light Masa Lambası")).toHaveCount(0);
});

for (const width of [320, 1440]) {
  test(`recently viewed rail fits at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/");
    await page.evaluate((key) => localStorage.setItem(key, JSON.stringify(["uzun-adli-urun", "daily-grid-defter", "kalem-seti"])), KEY);
    await page.reload();
    const rail = page.getByRole("region", { name: "Son baktıkların" });
    await expect(rail.getByText(/Çok uzun adlı/)).toBeVisible();
    await noOverflow(page, width);
    await page.screenshot({ path: `test-results/recommendations/recent-${width}.png`, fullPage: true });
  });
}

// N20 (8. tur): axe scan of the product page with the also-bought shelf and the recently viewed rail.
for (const width of [390, 1440]) {
  test(`also-bought shelf and recently viewed rail have no serious accessibility violations at ${width}px`, async ({ page }) => {
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/");
    await page.evaluate((key) => localStorage.setItem(key, JSON.stringify(["uzun-adli-urun", "daily-grid-defter", "kalem-seti"])), KEY);
    await page.goto("/urun/studio-kablosuz-kulaklik");
    await expect(page.getByTestId("also-bought")).toBeVisible();
    await expect(page.getByRole("region", { name: "Son baktıkların" })).toBeVisible();
    const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
    const blocking = results.violations
      .filter((v) => v.impact === "serious" || v.impact === "critical")
      .map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`);
    expect(blocking).toEqual([]);
  });
}
