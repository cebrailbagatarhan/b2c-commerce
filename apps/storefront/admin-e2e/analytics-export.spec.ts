import { readFile } from "node:fs/promises";
import { expect, test, type Page } from "@playwright/test";

const overview = { membersTotal: 29, membersVerified: 20, activeMembers7d: 7, logins7d: 12, paidOrders7d: 3, revenue7d: 1234.56, paidOrders30d: 9, revenue30d: 9876.54 };
const sales = { dataQuality: "INSUFFICIENT", method: "WEIGHTED", sampleDays: 1, paidOrdersInSample: 1, actualRevenue7d: 129.90, actualRevenueSample: 129.90, forecastRevenue7d: null, forecastRevenue30d: null, forecastOrders7d: null, note: 'Yetersiz veri; "özel" açıklama\nİkinci satır' };
const demand = [{ skuCode: "00129", productName: 'Türkçe; "Ürün"\nİkinci satır', sampleDays: 30, units7d: 0, units30d: 2, stockQuantity: -3, forecastUnits7d: null, expectedDailyUnits: null, stockCoverDays: null, stockRisk: "UNKNOWN", dataQuality: "INSUFFICIENT" }];

async function mockAnalytics(page: Page, roles = ["ADMIN"], rows: unknown[] = demand, failure = false) {
  const requests: string[] = [];
  await page.route("**/api/admin/**", (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    requests.push(path);
    if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "staff@example.test", roles } });
    if (failure) return route.fulfill({ status: 503, json: { error: "Veriler yüklenemedi." } });
    const responses: Record<string, unknown> = { overview, "analytics/sales-forecast": sales, "analytics/demand-forecast": rows };
    if (path === "analytics/demand-forecast") expect(url.searchParams.get("limit")).toBe("200");
    if (!(path in responses)) return route.fulfill({ status: 404 });
    return route.fulfill({ json: responses[path] });
  });
  return requests;
}

async function downloadReport(page: Page, name: string) {
  const pending = page.waitForEvent("download");
  await page.getByRole("button", { name: "CSV indir", exact: true }).click();
  const download = await pending;
  expect(download.suggestedFilename()).toMatch(new RegExp(`^29harf-${name}-.*Z\\.csv$`));
  expect(await download.failure()).toBeNull();
  const path = await download.path();
  expect(path).not.toBeNull();
  const bytes = await readFile(path!);
  expect([...bytes.subarray(0, 3)]).toEqual([0xef, 0xbb, 0xbf]);
  expect(bytes.toString("utf8")).toMatch(/\r\n$/);
  return bytes.toString("utf8").slice(1);
}

for (const width of [320, 1440]) {
  test(`analytics downloads contain the displayed data at ${width}px`, async ({ page }) => {
    const requests = await mockAnalytics(page);
    await page.setViewportSize({ width, height: 900 });
    for (const [route, name] of [["/", "ozet"], ["/satis-tahmini", "satis-tahmini"], ["/stok-talep", "stok-talep"]]) {
      await page.goto(route);
      await expect(page.getByRole("button", { name: "CSV indir" })).toBeVisible();
      const before = requests.length;
      const csv = await downloadReport(page, name);
      expect(requests).toHaveLength(before); // Export uses the authorized snapshot, no new endpoint.
      if (name === "ozet") {
        expect(csv).toContain('"Toplam üye";"Doğrulanmış üye"');
        expect(csv).toContain('"29";"20";"7";"12";"3";"1234,56";"9";"9876,54"\r\n');
      } else if (name === "satis-tahmini") {
        expect(csv).toContain('"INSUFFICIENT";"WEIGHTED";"1";"1";"129,9";"129,9";"";"";"";"Yetersiz veri; ""özel"" açıklama\nİkinci satır"\r\n');
      } else {
        expect(csv).toContain('"00129";"Türkçe; ""Ürün""\nİkinci satır";"30";"0";"2";"-3";"";"";"";"UNKNOWN";"INSUFFICIENT"\r\n');
        await expect(page.getByText(/görüntülenen 1 SKU/)).toBeVisible();
      }
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
      await page.screenshot({ path: `test-results/admin-export-${name}-${width}.png`, fullPage: true });
    }
  });
}

test("untrusted spreadsheet formulas stay text and the visible 200-row scope is explicit", async ({ page }) => {
  const attacks = ["=1+1", "+1+1", "-1+1", "@SUM(1)", "  =1+1", "\t=1+1", "\r=1+1", "＝1+1"];
  const rows = Array.from({ length: 200 }, (_, index) => ({ ...demand[0], skuCode: `SKU-${index}`, productName: attacks[index] ?? `Ürün ${index}`, forecastUnits7d: 1.5, expectedDailyUnits: 0.25, stockCoverDays: 2.5 }));
  rows[0].skuCode = "=2+2";
  await mockAnalytics(page, ["WAREHOUSE"], rows);
  await page.goto("/stok-talep");
  await expect(page.getByText(/görüntülenen 200 SKU kaydını içerir \(en fazla 200\)/)).toBeVisible();
  const csv = await downloadReport(page, "stok-talep");
  for (const attack of attacks) expect(csv).toContain(`"'${attack}"`);
  expect(csv).toContain('"\'=2+2";"\'=1+1"');
  expect(csv).toContain('"1,5";"0,25";"2,5"');
  expect(csv.split("\r\n").filter(Boolean)).toHaveLength(201);
});

test("empty report still downloads column headers", async ({ page }) => {
  await mockAnalytics(page, ["ADMIN"], []);
  await page.goto("/stok-talep");
  await expect(page.getByText(/görüntülenen 0 SKU/)).toBeVisible();
  const csv = await downloadReport(page, "stok-talep");
  expect(csv.split("\r\n").filter(Boolean)).toHaveLength(1);
  expect(csv).toContain('"SKU";"Ürün adı"');
});

test("export respects page roles and is absent after a data error", async ({ page }) => {
  const requests = await mockAnalytics(page, ["SUPPORT"]);
  await page.goto("/");
  await expect(page.getByRole("button", { name: "CSV indir" })).toBeVisible();
  for (const route of ["/satis-tahmini", "/stok-talep"]) {
    requests.length = 0;
    await page.goto(route);
    await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
    await expect(page.getByRole("button", { name: "CSV indir" })).toHaveCount(0);
    expect(requests).toEqual(["auth/me"]);
  }
  await page.unroute("**/api/admin/**");
  await mockAnalytics(page, ["ADMIN"], [], true);
  await page.goto("/stok-talep");
  await expect(page.locator(".admin-page-state [role=alert]")).toBeVisible();
  await expect(page.getByRole("button", { name: "CSV indir" })).toHaveCount(0);
});
