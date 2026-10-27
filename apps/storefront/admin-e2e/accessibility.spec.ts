import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// N20 accessibility scan of the staff panel against isolated mock responses (no backend, no credentials).
// Fails on serious/critical WCAG 2.x A/AA violations; minor/moderate findings are not gate-worthy here.

const TIME = "2026-10-03T08:00:00Z";
const staffMember = { id: 2, email: "depo@example.test", displayName: "Depo Personeli", status: "ACTIVE", roles: ["WAREHOUSE"], mustChangePassword: false, version: 1, createdAt: TIME, updatedAt: TIME };
const product = { id: 1, sourceKind: "ADMIN", erpProductId: "ADMIN-1", name: "Kontrol ürünü", slug: "kontrol-urunu", description: "", active: true, publicationStatus: "DRAFT", publishedAt: null, brandName: "Örnek Marka", categorySlug: "ev", categoryName: "Ev", skuCode: "00129", barcode: "0000012345678", publicPrice: 29.9, stockQuantity: 0, vatRate: 20, imageCount: 0, videoCount: 0, updatedAt: TIME, skuCount: 1, qualityIssues: ["MISSING_IMAGE"] };
const order = { orderKey: "TEST-29", accountId: 29, email: "customer@example.test", status: "PAID", fulfilmentStatus: "PENDING", currency: "TRY", grandTotal: 129.9, createdAt: TIME, paidAt: TIME };
const question = { id: 5, key: "11111111-1111-4111-8111-111111111111", productId: 9, productSlug: "test-urunu", productName: "Test ürünü", question: "Garanti süresi kaç yıl?", askerDisplay: "A*** Y.", status: "PENDING", reason: null, createdAt: TIME, publishedAt: null, moderatedAt: null, answer: null };

const review = { id: 7, key: "33333333-3333-4333-8333-333333333333", productId: 9, productSlug: "test-urunu", productName: "Test ürünü", rating: 4, title: "Memnun kaldım", body: "Ürün beklentimi karşıladı, kargo hızlıydı.", reviewerDisplay: "A*** Y.", status: "PENDING", reason: null, createdAt: TIME, publishedAt: null, moderatedAt: null, skuCode: "00129", orderKey: "TEST-29", fullyRefunded: false, countsTowardRating: false, reply: null };

async function mockAdmin(page: Page) {
  await page.route("**/api/csrf", (route) => route.fulfill({ json: { token: "test-only" } }));
  await page.route("**/api/admin/**", (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname.slice("/api/admin/".length);
    const json = (body: unknown) => route.fulfill({ json: body });
    if (path === "auth/me") return json({ id: 1, email: "staff@example.test", roles: ["ADMIN"] });
    if (path === "work-queue") return json({ computedAt: TIME, groups: [{ key: "orders", title: "Siparişler", description: "Hazırlanacak siparişler", count: 1, href: "/siparisler", items: [{ label: "TEST-29", href: "/siparisler/TEST-29" }] }] });
    if (path === "catalog-health") return json({ computedAt: TIME, publishedProducts: 1, totalIssues: 1, rules: [{ code: "MISSING_IMAGE", title: "Görseli olmayan ürün", description: "Yayında görseli yok.", severity: "medium", count: 1, publication: "DRAFT", quality: "image", href: "/urunler" }] });
    if (path === "system-health") return json({ overall: "warning", computedAt: TIME, checks: [
      { key: "durable_jobs", title: "Kalıcı işler", status: "ok", metrics: {}, message: "Normal", href: "/sistem-durumu" },
      { key: "notification_outbox", title: "E-posta kuyruğu", status: "warning", metrics: { dead: 1 }, message: "1 başarısız", href: "/bildirimler" },
      { key: "payment_reconciliation", title: "Ödeme uzlaştırma", status: "critical", metrics: { dead: 1 }, message: "1 başarısız", href: "/odeme-uzlastirma" },
    ], deadItems: [{ kind: "durable-jobs", id: 3, label: "TEST_JOB", attempts: 5, lastError: "zaman aşımı", at: TIME }] });
    if (path === "overview") return json({ membersTotal: 1, membersVerified: 1, activeMembers7d: 1, logins7d: 2, paidOrders7d: 1, revenue7d: 129.9, paidOrders30d: 1, revenue30d: 129.9 });
    if (path === "catalog/products/search") return json({ items: [product], total: 1, page: 0, size: 25 });
    if (path === "catalog/categories") return json([{ id: 1, slug: "ev", name: "Ev" }]);
    if (path === "catalog/sync") return json({ configured: false, source: "NETSIS", note: "Test ortamı", recentRuns: [] });
    if (path.startsWith("order-search")) return json({ items: [order], total: 1, page: 0, size: 25 });
    if (path === "staff") return json({ items: [staffMember], page: 0, size: 25, total: 1 });
    if (path.startsWith("fulfilment/queue")) return json({ total: 1, page: 0, size: 25, items: [{ orderKey: "ORD-1", taskStatus: "BEKLIYOR", assigneeStaffId: null, assigneeEmail: null, version: 0, paidAt: TIME, lineCount: 2, unitCount: 3, pickedUnits: 0 }] });
    if (path === "fulfilment/pick-lists") return json([]);
    if (path.startsWith("product-questions")) return json({ items: [question], page: 0, size: 25, totalItems: 1, counts: { PENDING: 1, PUBLISHED: 0, REJECTED: 0, HIDDEN: 0 } });
    if (path.startsWith("product-reviews")) return json({ items: [review], page: 0, size: 25, totalItems: 1, counts: { PENDING: 1, PUBLISHED: 0, REJECTED: 0, HIDDEN: 0 } });
    if (path === "staff/2") return json(staffMember);
    if (path.startsWith("audit-events")) return json({ items: [{ id: 1, actorId: 1, actorEmail: "staff@example.test", action: "STAFF_CREATED", targetType: "STAFF_ACCOUNT", targetKey: "2", metadata: { reason: "test" }, createdAt: TIME }], page: 0, size: 50, total: 1 });
    if (path.startsWith("payments/reconciliation")) return json({ items: [{ orderKey: "ORD-PAY-1", orderStatus: "PAYMENT_REVIEW", grandTotal: 129.9, currency: "TRY", attemptKey: "att-1", attemptStatus: "CAPTURED", provider: "fake", jobId: 11, reason: "MANUAL_REVIEW", jobStatus: "DEAD", jobAttempts: 3, lastError: null, openedAt: TIME, resolvedAt: null }], page: 0, size: 50, hasNext: false });
    if (path.startsWith("notifications")) return json([
      { id: 7, templateKey: "ORDER_PAID", recipientEmail: "customer@example.test", status: "UNKNOWN_DELIVERY", attempts: 1, sentAt: null, lastError: "delivery outcome unknown" },
      { id: 8, templateKey: "ORDER_PAID", recipientEmail: "other@example.test", status: "DEAD", attempts: 8, sentAt: null, lastError: "smtp" },
    ]);
    return route.fulfill({ status: 404, json: { error: "Unexpected test endpoint" } });
  });
}

const pages: [string, string][] = [
  ["/", "Üye ve satış görünümü"],
  ["/urunler", "Ürünler"],
  ["/siparisler", "Son siparişler"],
  ["/personel", "Personel"],
  ["/sistem-durumu", "Sistem durumu"],
  ["/depo", "Depo toplama kuyruğu"],
  ["/soru-cevap", "Soru & Cevap"],
  ["/degerlendirmeler", "Değerlendirmeler"],
  ["/personel/2", "Depo Personeli"],
  ["/denetim", "Denetim kaydı"],
  ["/odeme-uzlastirma", "Ödeme uzlaştırma"],
  ["/katalog-sagligi", "Katalog sağlığı"],
  ["/etiketler", "Barkod etiketleri"],
  ["/bildirimler", "E-posta teslimat durumu"],
];

for (const [path, heading] of pages) {
  for (const width of [1440, 390]) {
    test(`admin ${path} has no serious accessibility violations at ${width}px`, async ({ page }) => {
      await mockAdmin(page);
      await page.setViewportSize({ width, height: 900 });
      await page.goto(path);
      await expect(page.getByRole("heading", { name: heading, level: 1 })).toBeVisible();
      // Let client-side data settle so the scanned DOM is the loaded state, not the skeleton.
      await expect(page.getByText(/yükleniyor/i)).toHaveCount(0);
      const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
      const blocking = results.violations.filter((v) => v.impact === "serious" || v.impact === "critical");
      expect(blocking.map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`)).toEqual([]);
    });
  }
}
