import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Runs against the fixture storefront (no backend): the BFF endpoints are mocked at the network layer.

test("header search shows suggestions, supports the keyboard and still submits to /arama", async ({ page }) => {
  const queries: string[] = [];
  await page.route("**/api/v1/search/suggest**", async (route) => {
    const q = new URL(route.request().url()).searchParams.get("q") ?? "";
    queries.push(q);
    await route.fulfill({ json: [`${q} seti`, `${q} kalemi`] });
  });

  await page.goto("/");
  const box = page.getByRole("combobox", { name: "Ürün, kategori veya marka ara" });
  await expect(box).toHaveAttribute("aria-expanded", "false");

  await box.fill("d");
  await page.waitForTimeout(400);
  expect(queries).toHaveLength(0); // below the two-character minimum

  await box.fill("defter");
  const list = page.getByRole("listbox", { name: "Arama önerileri" });
  await expect(list).toBeVisible();
  await expect(box).toHaveAttribute("aria-expanded", "true");
  await expect(list.getByRole("option")).toHaveCount(2);

  await box.press("ArrowDown");
  await expect(list.getByRole("option").first()).toHaveAttribute("aria-selected", "true");
  const activeId = await list.getByRole("option").first().getAttribute("id");
  await expect(box).toHaveAttribute("aria-activedescendant", activeId!);

  await box.press("Escape");
  await expect(list).toBeHidden();
  await expect(box).toHaveAttribute("aria-expanded", "false");

  await box.fill("defter k");
  await expect(list).toBeVisible();
  await box.press("ArrowDown");
  await box.press("Enter");
  await expect(page).toHaveURL(/\/arama\?q=defter%20k%20seti/);
});

test("autocomplete closes silently when the API fails and Enter submits the typed text", async ({ page }) => {
  await page.route("**/api/v1/search/suggest**", (route) => route.fulfill({ status: 503, body: "" }));
  await page.goto("/");
  const box = page.getByRole("combobox", { name: "Ürün, kategori veya marka ara" });
  await box.fill("kulaklık");
  await page.waitForTimeout(500);
  await expect(page.getByRole("listbox", { name: "Arama önerileri" })).toBeHidden();
  await box.press("Enter");
  await expect(page).toHaveURL(/\/arama\?q=kulakl/);
});

test("recently viewed rail is built from live API data, excludes the current product and can be cleared", async ({ page }) => {
  const requested: string[] = [];
  await page.route(/\/api\/v1\/catalog\/products\?slugs=/, async (route) => {
    const slugs = (new URL(route.request().url()).searchParams.get("slugs") ?? "").split(",");
    requested.push(slugs.join(","));
    await route.fulfill({
      json: {
        items: slugs.filter((slug) => slug !== "compact-tr-klavye").map((slug) => ({
          slug, categorySlug: "elektronik", brand: "29 Harf Seçkisi", name: `Canlı ${slug}`,
          description: null, publicPrice: 123.45, currency: "TRY", imageUrl: null, imageAlt: null,
        })),
        page: 0, size: slugs.length, totalItems: slugs.length, totalPages: 1,
      },
    });
  });

  await page.goto("/urun/studio-kablosuz-kulaklik");
  await expect(page.getByRole("heading", { name: "Son baktıkların" })).toHaveCount(0);

  await page.goto("/urun/compact-tr-klavye");
  await page.goto("/urun/soft-light-masa-lambasi");
  // Newest first, current product excluded.
  await expect.poll(() => requested.at(-1)).toBe("compact-tr-klavye,studio-kablosuz-kulaklik");
  const rail = page.getByRole("region", { name: "Son baktıkların" });
  await expect(rail.getByRole("link")).toHaveCount(1); // the unpublished one was filtered by the API
  await expect(rail.getByText("Canlı studio-kablosuz-kulaklik")).toBeVisible();

  await rail.getByRole("button", { name: "Son baktıklarım listesini temizle" }).click();
  await expect(rail).toHaveCount(0);
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "Son baktıkların" })).toHaveCount(0);
});

test("product page share row offers copy and WhatsApp without tracking parameters", async ({ page }) => {
  await page.goto("/urun/studio-kablosuz-kulaklik?utm_source=test");
  const share = page.getByRole("group", { name: "Ürünü paylaş" });
  const wa = share.getByRole("link", { name: "WhatsApp ile gönder" });
  const href = await wa.getAttribute("href");
  expect(href).toContain("https://wa.me/?text=");
  expect(decodeURIComponent(href!)).toContain("/urun/studio-kablosuz-kulaklik");
  expect(decodeURIComponent(href!)).not.toContain("utm_");
  await expect(share.getByRole("button", { name: "Bağlantıyı kopyala" })).toBeVisible();
});
