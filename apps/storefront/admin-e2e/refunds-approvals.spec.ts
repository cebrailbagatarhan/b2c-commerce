import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Isolated UI responses; no real provider, no staff credentials and no production data.

function context(overrides: Record<string, unknown> = {}) {
  return {
    returnKey: "ret_test", orderKey: "ord_test", returnStatus: "RECEIVED", eligible: true, message: null,
    providerEnabled: true, currency: "TRY", capturedAmount: 165, refundedAmount: 0, remainingCap: 165,
    shippingGross: 30, shippingRefunded: false, includeShipping: false, merchandiseTotal: 90, shippingTotal: 0,
    total: 90, exceedsCap: false, requiresApproval: false, approvalThreshold: 1000,
    lines: [
      { lineNo: 1, productName: "Test ürün A", skuCode: "SKU-A", orderedQuantity: 2, lineGross: 90, returnQuantity: 1, refundedQuantity: 0, remainingQuantity: 1, refundableAmount: 45 },
      { lineNo: 2, productName: "Test ürün B", skuCode: "SKU-B", orderedQuantity: 1, lineGross: 45, returnQuantity: 1, refundedQuantity: 0, remainingQuantity: 1, refundableAmount: 45 },
    ],
    refunds: [], ...overrides,
  };
}

function refund(overrides: Record<string, unknown> = {}) {
  return {
    refundKey: "rf_test", kind: "RETURN", status: "SUCCEEDED", amount: 120, merchandiseAmount: 90, shippingAmount: 30,
    currency: "TRY", reason: "İade talebi ret_test", orderKey: "ord_test", returnKey: "ret_test", failureCode: null,
    failureMessage: null, needsAttention: false, attentionReason: null, attempts: 1, approvalKey: null,
    requestedBy: "staff@example.test", approvedBy: null, version: 1, createdAt: "2026-10-14T10:00:00Z", completedAt: null,
    lines: [], ...overrides,
  };
}

const returnRequest = (status: string) => ({
  returnKey: "ret_test", orderKey: "ord_test", reason: "DAMAGED", comment: "Test", status, version: 2,
  refundStatus: "WAITING_PROVIDER", refundEnabled: false, createdAt: "2026-10-14T09:00:00Z",
  lines: [{ lineNo: 1, productName: "Test ürün A", skuCode: "SKU-A", quantity: 1 }], events: [],
});

for (const width of [320, 1440]) {
  test(`refund panel computes, replays the request key and shows history at ${width}px`, async ({ page }) => {
    const posts: { key: string; includeShipping: boolean }[] = [];
    const gets: string[] = [];
    let created = false;
    let failFirst = true;
    await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
    await page.route("**/api/admin/**", async (route) => {
      const url = new URL(route.request().url());
      const path = url.pathname;
      if (path.endsWith("auth/me")) return route.fulfill({ json: { id: 1, email: "staff@example.test", roles: ["SUPPORT"] } });
      if (path.endsWith("/returns/ret_test/refund") && route.request().method() === "GET") {
        gets.push(url.search);
        const shipping = url.searchParams.get("includeShipping") === "true";
        return route.fulfill({ json: context({
          includeShipping: shipping, shippingTotal: shipping ? 30 : 0, total: shipping ? 120 : 90,
          refunds: created ? [refund({ status: "SUBMITTED", needsAttention: false })] : [],
        }) });
      }
      if (path.endsWith("/returns/ret_test/refund") && route.request().method() === "POST") {
        const body = route.request().postDataJSON();
        posts.push({ key: body.idempotencyKey, includeShipping: body.includeShipping });
        if (failFirst) { failFirst = false; return route.fulfill({ status: 503, json: { error: "Geçici hata." } }); }
        created = true;
        return route.fulfill({ json: refund({ status: "SUBMITTED" }) });
      }
      if (path.endsWith("/returns/ret_test")) return route.fulfill({ json: returnRequest("RECEIVED") });
      return route.fulfill({ status: 404, json: { error: "Unexpected" } });
    });
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/iadeler/ret_test");
    await expect(page.getByRole("heading", { name: "Para iadesi", exact: true })).toBeVisible();
    await expect(page.getByRole("table", { name: "İade edilebilir tutar dökümü" }).getByText("Test ürün A")).toBeVisible();
    await expect(page.getByText("Toplam: ₺90,00")).toBeVisible();

    await page.getByLabel(/Kargo ücretini de iade et/).check();
    await expect(page.getByText("Toplam: ₺120,00")).toBeVisible();
    expect(gets).toEqual(["?includeShipping=false", "?includeShipping=true"]);

    await page.getByRole("button", { name: "Para iadesini talep et" }).click();
    await expect(page.getByRole("alert").filter({ hasText: "Geçici hata." })).toBeVisible();
    await page.getByRole("button", { name: "Para iadesini talep et" }).click();
    await expect(page.getByRole("status").filter({ hasText: "Talep kaydedildi" })).toBeVisible();
    // The same idempotency key is reused for the retry, so a lost response can never refund twice.
    expect(posts).toHaveLength(2);
    expect(posts[0].key).toMatch(/^[a-f0-9-]{36}$/);
    expect(posts[1].key).toBe(posts[0].key);
    expect(posts[1].includeShipping).toBe(true);
    await expect(page.getByRole("table", { name: "Para iadesi geçmişi" }).getByText("Sağlayıcıda işleniyor")).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  });
}

test("refund panel explains approval, cap and closed provider", async ({ page }) => {
  let mode: "approval" | "closed" | "cap" = "approval";
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path.endsWith("auth/me")) return route.fulfill({ json: { id: 1, email: "staff@example.test", roles: ["MANAGEMENT"] } });
    if (path.endsWith("/returns/ret_test/refund")) {
      if (mode === "approval") return route.fulfill({ json: context({ total: 1500, requiresApproval: true, remainingCap: 1500 }) });
      if (mode === "closed") return route.fulfill({ json: context({ providerEnabled: false }) });
      return route.fulfill({ json: context({ exceedsCap: true, remainingCap: 10 }) });
    }
    if (path.endsWith("/returns/ret_test")) return route.fulfill({ json: returnRequest("APPROVED") });
    return route.fulfill({ status: 404, json: { error: "Unexpected" } });
  });
  await page.goto("/iadeler/ret_test");
  await expect(page.getByText(/ikinci bir yetkilinin onayı gerekir/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Para iadesini talep et" })).toBeEnabled();
  mode = "closed";
  await page.reload();
  await expect(page.getByText(/ödemesi sağlayıcısı henüz bağlı değil/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Para iadesini talep et" })).toBeDisabled();
  mode = "cap";
  await page.reload();
  await expect(page.getByRole("alert").filter({ hasText: "kalan iade limitini aşıyor" })).toBeVisible();
  await expect(page.getByRole("button", { name: "Para iadesini talep et" })).toBeDisabled();
});

test("order page loads refund history only when asked and files a goodwill refund for approval", async ({ page }) => {
  const requests: string[] = [];
  let goodwill: Record<string, unknown> | null = null;
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    requests.push(`${route.request().method()} ${path.replace("/api/admin/", "")}`);
    if (path.endsWith("auth/me")) return route.fulfill({ json: { id: 1, email: "staff@example.test", roles: ["SUPPORT"] } });
    if (path.endsWith("/orders/ord_test/refunds")) {
      return route.fulfill({ json: { orderKey: "ord_test", currency: "TRY", capturedAmount: 100, refundedAmount: goodwill ? 25 : 0, remainingCap: goodwill ? 75 : 100, providerEnabled: true, approvalThreshold: 1000, refunds: goodwill ? [refund({ kind: "GOODWILL", status: "PENDING_APPROVAL", amount: 25, merchandiseAmount: 25, shippingAmount: 0, returnKey: null })] : [] } });
    }
    if (path.endsWith("/orders/ord_test/goodwill-refund")) {
      goodwill = route.request().postDataJSON();
      return route.fulfill({ json: refund({ kind: "GOODWILL", status: "PENDING_APPROVAL" }) });
    }
    if (path.endsWith("/orders/ord_test")) {
      return route.fulfill({ json: { customerEmail: "customer@example.test", detail: { order: { orderKey: "ord_test", status: "PAID", fulfilmentStatus: "DELIVERED", grandTotal: 100, createdAt: "2026-10-14T10:00:00Z" }, lines: [], events: [], shipments: [], invoice: { message: "Fatura düzenlenmedi." } }, addresses: { shipping: {}, billing: {} }, assignment: { staffId: null, email: null, version: 0 }, notes: [], payments: [], returns: { requests: [] } } });
    }
    return route.fulfill({ status: 404, json: { error: "Unexpected" } });
  });
  await page.goto("/siparisler/ord_test");
  await expect(page.getByRole("heading", { name: "ord_test", exact: true })).toBeVisible();
  expect(requests.some((entry) => entry.includes("/refunds") || entry.includes("goodwill"))).toBe(false);
  await page.getByRole("button", { name: /İade ödemelerini ve iyi niyet iadesini göster/ }).click();
  await expect(page.getByText(/kalan iade limiti ₺100,00/)).toBeVisible();
  await page.getByLabel("Tutar (TRY)").fill("25,00");
  await page.getByLabel("Neden").selectOption("DELAYED_DELIVERY");
  await page.getByLabel("Açıklama").fill("Teslimat gecikti");
  await page.getByRole("button", { name: "İyi niyet iadesi talep et" }).click();
  await expect(page.getByRole("status").filter({ hasText: "onaya gönderildi" })).toBeVisible();
  expect(goodwill).toMatchObject({ amount: 25, reasonCode: "DELAYED_DELIVERY", reason: "Teslimat gecikti" });
  expect((goodwill as unknown as { idempotencyKey: string }).idempotencyKey).toMatch(/^[a-f0-9-]{36}$/);
  await expect(page.getByRole("table", { name: "Para iadesi geçmişi" }).getByText("Onay bekliyor")).toBeVisible();
});

function approval(overrides: Record<string, unknown> = {}) {
  return {
    approvalKey: "apr_1", type: "REFUND", subjectRef: "rf_1",
    payload: { refundKey: "rf_1", orderKey: "ord_1", kind: "RETURN", returnKey: "ret_1", merchandiseAmount: "1500.00", shippingAmount: "0.00" },
    amount: 1500, currency: "TRY", status: "PENDING", requestedByStaffId: 2, requestedByEmail: "support@example.test",
    decidedByStaffId: null, decidedByEmail: null, decisionNote: null, requestedAt: "2026-10-14T08:00:00Z",
    expiresAt: "2026-10-16T08:00:00Z", decidedAt: null, version: 0, ...overrides,
  };
}

for (const width of [320, 1440]) {
  test(`approvals page decides requests, blocks self-approval and requires a rejection note at ${width}px`, async ({ page }) => {
    let items = [
      approval(),
      approval({ approvalKey: "apr_own", subjectRef: "rf_own", requestedByStaffId: 1, requestedByEmail: "me@example.test", amount: 2000, payload: { refundKey: "rf_own", orderKey: "ord_2", kind: "GOODWILL", reasonCode: "DELAYED_DELIVERY", merchandiseAmount: "2000.00", shippingAmount: "0.00" } }),
      approval({ approvalKey: "apr_pw", type: "STAFF_PASSWORD_RESET", subjectRef: "staff:9", payload: { staffId: 9 }, amount: null, currency: null }),
    ];
    const decisions: { path: string; body: Record<string, unknown> }[] = [];
    await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
    await page.route("**/api/admin/**", async (route) => {
      const url = new URL(route.request().url());
      const path = url.pathname.replace("/api/admin/", "");
      if (path === "auth/me") return route.fulfill({ json: { id: 1, email: "me@example.test", roles: ["MANAGEMENT"] } });
      if (path === "approvals") return route.fulfill({ json: { items: url.searchParams.get("status") === "PENDING" ? items : [], total: items.length, page: 0, size: 25 } });
      const decision = path.match(/^approvals\/(apr_[a-z0-9]+)\/(approve|reject)$/);
      if (decision) {
        const body = route.request().postDataJSON();
        decisions.push({ path, body });
        items = items.filter((entry) => entry.approvalKey !== decision[1]);
        return route.fulfill({ json: { approval: approval({ approvalKey: decision[1], status: decision[2] === "approve" ? "APPROVED" : "REJECTED" }), result: decision[1] === "apr_pw" && decision[2] === "approve" ? { temporaryPassword: "Tmp-Pass-Once-12345" } : {} } });
      }
      return route.fulfill({ status: 404, json: { error: "Unexpected" } });
    });
    await page.setViewportSize({ width, height: 900 });
    await page.goto("/onaylar");
    await expect(page.getByRole("heading", { name: "Onay bekleyenler", exact: true })).toBeVisible();
    await expect(page.getByText("Sipariş:").first()).toBeVisible();
    const table = page.getByRole("table", { name: "Onay talepleri" });
    const ownRow = table.getByRole("row").filter({ hasText: "me@example.test" });
    await expect(ownRow.getByRole("button", { name: "Onayla" })).toBeDisabled();
    await expect(ownRow.getByText("Kendi talebinizi onaylayamazsınız.")).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);

    // Reject needs a note.
    const refundRow = table.getByRole("row").filter({ hasText: "support@example.test" }).first();
    await refundRow.getByRole("button", { name: "Reddet" }).click();
    await refundRow.getByRole("button", { name: "Reddi kaydet" }).click();
    await expect(page.getByRole("alert").filter({ hasText: "Ret için açıklama yazın." })).toBeVisible();
    expect(decisions).toHaveLength(0);
    await refundRow.getByLabel("Ret açıklaması (zorunlu)").fill("Gerekçe yetersiz");
    await refundRow.getByRole("button", { name: "Reddi kaydet" }).click();
    await expect(page.getByText("Sipariş:")).toHaveCount(1);
    expect(decisions).toEqual([{ path: "approvals/apr_1/reject", body: { version: 0, note: "Gerekçe yetersiz" } }]);

    // Approving a password reset reveals the one-time password to the approver.
    await table.getByRole("row").filter({ hasText: "Personel parola sıfırlama" }).getByRole("button", { name: "Onayla" }).click();
    await expect(page.getByText("Tmp-Pass-Once-12345")).toBeVisible();
    expect(decisions[1]).toEqual({ path: "approvals/apr_pw/approve", body: { version: 0, note: "" } });
    await page.getByRole("button", { name: "Gizle" }).click();
    await expect(page.getByText("Tmp-Pass-Once-12345")).toHaveCount(0);
  });
}

test("support staff cannot open the approvals page", async ({ page }) => {
  let reads = 0;
  await page.route("**/api/admin/**", (route) => {
    if (new URL(route.request().url()).pathname.endsWith("auth/me")) return route.fulfill({ json: { id: 1, email: "support@example.test", roles: ["SUPPORT"] } });
    reads++;
    return route.fulfill({ status: 403 });
  });
  await page.goto("/onaylar");
  await expect(page.getByRole("heading", { name: "Bu sayfaya erişiminiz yok" })).toBeVisible();
  expect(reads).toBe(0);
});
