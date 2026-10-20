import { brand } from "@29harf/ui/brand";
import { readFile } from "node:fs/promises";
import { createRequire } from "node:module";
import path from "node:path";
import { pathToFileURL } from "node:url";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

const overview = { membersTotal: 29, membersVerified: 20, activeMembers7d: 7, logins7d: 12, paidOrders7d: 3, revenue7d: 1234.56, paidOrders30d: 9, revenue30d: 9876.54 };
const sales = { dataQuality: "INSUFFICIENT", method: "WEIGHTED", sampleDays: 1, paidOrdersInSample: 1, actualRevenue7d: 129.90, actualRevenueSample: 129.90, forecastRevenue7d: null, forecastRevenue30d: null, forecastOrders7d: null, note: 'Yetersiz veri; "özel" açıklama\nİkinci satır' };
const demand = [{ skuCode: "00129", productName: 'Türkçe; "Ürün"\nİkinci satır', sampleDays: 30, units7d: 0, units30d: 2, stockQuantity: -3, forecastUnits7d: null, expectedDailyUnits: null, stockCoverDays: null, stockRisk: "UNKNOWN", dataQuality: "INSUFFICIENT" }];

const adminRequire = createRequire(path.resolve(__dirname, "../../admin/package.json"));

async function nativeDownload(page: Page, format: "xlsx" | "pdf", name: string, output: string) {
  const pending = page.waitForEvent("download");
  await page.getByRole("button", { name: format === "xlsx" ? "Excel indir" : "PDF indir", exact: true }).click();
  const download = await pending;
  expect(download.suggestedFilename()).toMatch(new RegExp(`^29harf-${name}-.*Z\\.${format}$`));
  expect(await download.failure()).toBeNull();
  await download.saveAs(output);
  return readFile(output);
}

async function readWorkbook(bytes: Buffer) {
  const { Workbook } = adminRequire("exceljs");
  const workbook = new Workbook();
  await workbook.xlsx.load(bytes);
  return workbook.getWorksheet("Rapor");
}

async function readPdf(bytes: Buffer) {
  const { getDocument } = await import(pathToFileURL(adminRequire.resolve("pdfjs-dist/legacy/build/pdf.mjs")).href);
  const loading = getDocument({ data: new Uint8Array(bytes), isEvalSupported: false });
  const document = await loading.promise;
  const pages: string[] = [];
  for (let i = 1; i <= document.numPages; i++) {
    const page = await document.getPage(i);
    const content = await page.getTextContent();
    pages.push(content.items.map((item: { str?: string }) => item.str ?? "").join(" "));
  }
  await loading.destroy();
  return pages;
}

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
    await expect(page.getByRole("button", { name: "Excel indir" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "PDF indir" })).toHaveCount(0);
    expect(requests).toEqual(["auth/me"]);
  }
  await page.unroute("**/api/admin/**");
  await mockAnalytics(page, ["ADMIN"], [], true);
  await page.goto("/stok-talep");
  await expect(page.locator(".admin-page-state [role=alert]")).toBeVisible();
  await expect(page.getByRole("button", { name: "CSV indir" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "Excel indir" })).toHaveCount(0);
  await expect(page.getByRole("button", { name: "PDF indir" })).toHaveCount(0);
});

for (const width of [320, 1440]) {
  test(`native Excel and PDF downloads preserve report values at ${width}px`, async ({ page }, testInfo) => {
    test.setTimeout(60_000);
    const requests = await mockAnalytics(page);
    await page.setViewportSize({ width, height: 900 });
    for (const [route, name] of [["/", "ozet"], ["/satis-tahmini", "satis-tahmini"], ["/stok-talep", "stok-talep"]]) {
      await page.goto(route);
      await expect(page.getByRole("button", { name: "Excel indir" })).toBeVisible();
      const before = requests.length;
      const sheet = await readWorkbook(await nativeDownload(page, "xlsx", name, testInfo.outputPath(`${name}.xlsx`)));
      expect(sheet.getCell("A1").value).toContain(brand.name);
      expect(sheet.views[0].ySplit).toBe(5);
      if (name === "ozet") {
        expect(sheet.getCell("A6").value).toBe(29);
        expect(sheet.getCell("F6").value).toBe(1234.56);
        expect(sheet.getCell("H6").value).toBe(9876.54);
      } else if (name === "satis-tahmini") {
        expect(sheet.getCell("E6").value).toBe(129.9);
        for (const cell of ["G6", "H6", "I6"]) expect(sheet.getCell(cell).value).toBeNull();
        expect(sheet.getCell("J6").value).toBe(sales.note);
      } else {
        expect(sheet.getCell("A6").value).toBe("00129");
        expect(sheet.getCell("A6").numFmt).toBe("@");
        expect(sheet.getCell("B6").value).toBe(demand[0].productName);
        expect(sheet.getCell("D6").value).toBe(0);
        expect(sheet.getCell("F6").value).toBe(-3);
        expect(sheet.getCell("G6").value).toBeNull();
      }
      const pdf = await readPdf(await nativeDownload(page, "pdf", name, testInfo.outputPath(`${name}.pdf`)));
      expect(pdf).toHaveLength(1);
      expect(pdf[0]).toContain(brand.name.toLocaleUpperCase("tr-TR"));
      expect(pdf[0]).toContain("1 / 1");
      expect(pdf[0]).not.toContain("undefined");
      if (name === "ozet") expect(pdf[0]).toContain("1.234,56");
      else if (name === "satis-tahmini") expect(pdf[0]).toContain('Yetersiz veri; "özel" açıklama');
      else { expect(pdf[0]).toContain("00129"); expect(pdf[0]).toContain("Türkçe;"); }
      expect(requests).toHaveLength(before);
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
      await page.screenshot({ path: testInfo.outputPath(`${name}-${width}.png`), fullPage: true });
    }
  });
}

test("Excel keeps formulas as text; PDF paginates all 200 rows with repeated headings", async ({ page }, testInfo) => {
  test.setTimeout(60_000);
  const rows = Array.from({ length: 200 }, (_, index) => ({ ...demand[0], skuCode: `SKU-${index.toString().padStart(3, "0")}`, productName: index === 0 ? "=HYPERLINK(\"https://example.invalid\")" : `İğne Şişe Çorap Özel Ürün ${index}`, forecastUnits7d: 1.5, expectedDailyUnits: 0.25, stockCoverDays: 2.5 }));
  rows[1].skuCode = "+1+1";
  rows[2].productName = "UzunÜrünAdı".repeat(40);
  await mockAnalytics(page, ["WAREHOUSE"], rows);
  await page.goto("/stok-talep");
  const sheet = await readWorkbook(await nativeDownload(page, "xlsx", "stok-talep", testInfo.outputPath("stok-200.xlsx")));
  expect(sheet.rowCount).toBe(205);
  expect(sheet.getCell("B6").value).toBe(rows[0].productName);
  expect(sheet.getCell("B6").formula).toBeUndefined();
  expect(sheet.getCell("A7").value).toBe("+1+1");
  expect(sheet.getCell("A7").formula).toBeUndefined();
  expect(sheet.getCell("B8").value).toBe(rows[2].productName);
  expect(sheet.getCell("A205").value).toBe("SKU-199");
  const pages = await readPdf(await nativeDownload(page, "pdf", "stok-talep", testInfo.outputPath("stok-200.pdf")));
  expect(pages.length).toBeGreaterThan(1);
  for (const [index, text] of pages.entries()) {
    expect(text).toContain("SKU");
    expect(text).toContain("Ürün adı");
    expect(text).toContain(`${index + 1} / ${pages.length}`);
  }
  expect(pages.join(" ")).toContain("İğne Şişe Çorap Özel Ürün 199");
  expect(pages.at(-1)).toContain("SKU-199");
});

test("empty native reports remain valid and downloadable", async ({ page }, testInfo) => {
  await mockAnalytics(page, ["ADMIN"], []);
  await page.goto("/stok-talep");
  const sheet = await readWorkbook(await nativeDownload(page, "xlsx", "stok-talep", testInfo.outputPath("empty.xlsx")));
  expect(sheet.getCell("A5").value).toBe("SKU");
  expect(sheet.getCell("A6").value).toBe("Bu raporda kayıt bulunmuyor.");
  const pages = await readPdf(await nativeDownload(page, "pdf", "stok-talep", testInfo.outputPath("empty.pdf")));
  expect(pages.join(" ")).toContain("Bu raporda kayıt bulunmuyor.");
});
