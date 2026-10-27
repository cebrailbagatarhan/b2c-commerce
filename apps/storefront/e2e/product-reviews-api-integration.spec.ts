import { execFileSync } from "node:child_process";
import AxeBuilder from "@axe-core/playwright";
import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation (JSON-LD, hydration).
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Browser coverage of verified product reviews against a real API (STOREFRONT_CATALOG_SOURCE=api).
// A review needs a PAID, DELIVERED order line, which has no customer-facing way to be created in a
// test (real payment and carrier are external), so the test prepares and moderates through psql.
// It therefore runs only when STOREFRONT_REVIEW_E2E_PSQL (a libpq connection URI of the API's
// database) is set; otherwise it is skipped. Title contains "customer account" for the CI grep.

const psqlUri = process.env.STOREFRONT_REVIEW_E2E_PSQL;
const skip = process.env.STOREFRONT_CATALOG_SOURCE !== "api" || !psqlUri;
const unique = () => `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;
const SLUG = "daily-grid-defter";

function sql(statement: string): string {
  return execFileSync("psql", [psqlUri!, "-v", "ON_ERROR_STOP=1", "-At", "-c", statement], { encoding: "utf8" }).trim();
}

function deliveredOrderFor(email: string): number {
  const account = sql(`select id from customer_accounts where email = '${email}'`);
  sql(`insert into commerce_carts(customer_account_id,status) values(${account},'OPEN') on conflict do nothing`);
  const cart = sql(`select id from commerce_carts where customer_account_id = ${account} limit 1`);
  const draft = sql(`insert into checkout_drafts(account_id,cart_id,shipping_method,terms_version,terms_accepted_at,quote_fingerprint,quoted_grand_total,step,expires_at,closed_at)
    values(${account},${cart},'STANDARD','t1',now(),repeat('d',64),100,'PAYMENT',now() + interval '15 minutes',now()) returning id`).split("\n")[0];
  const key = `rv-e2e-${unique()}`;
  const order = sql(`insert into commerce_orders(order_key,account_id,checkout_draft_id,idempotency_key,status,fulfilment_status,currency,merchandise_gross,discount,shipping_gross,
      net_total,vat_total,grand_total,shipping_method,shipping_address_snapshot,billing_address_snapshot,terms_version,terms_accepted_at,quote_fingerprint,reservation_expires_at,paid_at)
    values('${key}',${account},${draft},'idem-${key}','PAID','DELIVERED','TRY',100,0,0,100,0,100,'STANDARD','{}'::jsonb,'{}'::jsonb,'t1',now(),repeat('e',64),now() + interval '15 minutes',now()) returning id`).split("\n")[0];
  sql(`insert into commerce_order_lines(order_id,line_no,sku_id,sku_code,product_slug,product_name,quantity,unit_gross,vat_rate,original_gross,discount,net,vat,gross)
    select ${order},1,s.id,s.sku_code,p.slug,p.name,1,100,20,100,0,83.33,16.67,100
    from catalog_skus s join catalog_products p on p.id = s.product_id where p.slug = '${SLUG}' order by s.id limit 1`);
  sql(`insert into commerce_shipments(order_id,package_key,carrier_name,status,shipped_at,delivered_at) values(${order},'pkg-1','Test Kargo','DELIVERED',now(),now())`);
  return Number(order);
}

async function blockingViolations(page: Page) {
  const results = await new AxeBuilder({ page }).withTags(["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"]).analyze();
  return results.violations
    .filter((v) => v.impact === "serious" || v.impact === "critical")
    .map((v) => `${v.id} (${v.impact}): ${v.nodes.map((n) => n.target.join(" ")).slice(0, 4).join(" | ")}`);
}

async function signUp(page: Page, email: string, password: string) {
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();
  await expect(page).toHaveURL(/\/hesabim\?new=1/);
}

test("customer account product review: purchase gate, moderation, real rating and refund policy", async ({ page }) => {
  test.skip(skip, "Needs the API integration job plus STOREFRONT_REVIEW_E2E_PSQL.");
  sql("delete from product_reviews");
  const email = `browser-rv-${unique()}@example.test`;

  // No reviews: no stars, no average, no aggregateRating in JSON-LD, section still renders.
  await page.goto(`/urun/${SLUG}`);
  const section = page.getByRole("region", { name: "Değerlendirmeler" });
  await expect(section).toBeVisible();
  await expect(section.getByText("henüz değerlendirme yok")).toBeVisible();
  expect(await page.content()).not.toContain("aggregateRating");
  await expect(section.getByRole("link", { name: "Giriş yap" })).toHaveAttribute("href", /\/hesap\/giris\?next=/);

  await signUp(page, email, "ReviewPass-12345");
  await page.goto(`/urun/${SLUG}`);
  await expect(section.getByText("Yalnızca bu ürünü satın alıp teslim alan müşteriler")).toBeVisible();
  await expect(section.getByRole("button", { name: "Değerlendirmeyi gönder" })).toHaveCount(0);

  // Delivered purchase: the form appears and the account lists the product as awaiting a review.
  deliveredOrderFor(email);
  await page.goto("/hesabim#degerlendirme-bekleyenler");
  const awaiting = page.getByRole("region", { name: "Değerlendirme bekleyen ürünler" });
  await expect(awaiting.getByRole("link", { name: "Daily Grid Spiralli Defter" })).toBeVisible();

  await page.goto(`/urun/${SLUG}`);
  const submit = section.getByRole("button", { name: "Değerlendirmeyi gönder" });
  await expect(submit).toBeVisible();
  expect(await blockingViolations(page)).toEqual([]); // review form state
  await submit.click();
  await expect(section.getByRole("alert").filter({ hasText: "1 ile 5 arasında" })).toBeVisible();
  await section.getByLabel("4 yıldız").check();
  await section.getByLabel(/^Yorumun/).fill("Detaylar www.ornek-site.com adresinde, bakar mısınız?");
  await submit.click();
  await expect(section.getByRole("alert").filter({ hasText: "web adresi" })).toBeVisible();
  await section.getByLabel(/^Yorumun/).fill("Kağıt kalitesi gayet iyi, spiral sağlam duruyor.");
  await section.getByLabel(/^Başlık/).fill("Memnun kaldım");
  await submit.click();
  await expect(section.getByText("İncelendikten sonra yayımlanacak")).toBeVisible();

  // Pending: not public, not counted, visible to the author in Hesabım.
  await page.reload();
  await expect(section.getByText("Kağıt kalitesi gayet iyi")).toHaveCount(0);
  await expect(section.getByText("Bu ürünü değerlendirdin: 4/5 — İnceleniyor.")).toBeVisible();
  expect(await page.content()).not.toContain("aggregateRating");
  await page.goto("/hesabim#degerlendirmelerim");
  const mine = page.getByRole("region", { name: "Değerlendirmelerim" });
  await expect(mine.getByText("İnceleniyor")).toBeVisible();

  // Published: real average and count, JSON-LD, card rating.
  sql(`update product_reviews set status = 'PUBLISHED', published_at = now() where product_id = (select id from catalog_products where slug = '${SLUG}')`);
  await page.goto(`/urun/${SLUG}`);
  await expect(section.getByText("Kağıt kalitesi gayet iyi")).toBeVisible();
  await expect(section.getByLabel("Ortalama puan 5 üzerinden 4,0")).toBeVisible();
  await expect(section.getByText("1 değerlendirme").first()).toBeVisible();
  await expect(section.getByText("Satın alan müşteri")).toBeVisible();
  expect(await blockingViolations(page)).toEqual([]); // summary, distribution and review list state
  const ld = (await page.locator('script[type="application/ld+json"]').allTextContents()).join("\n");
  expect(ld).toContain('"ratingValue":"4.0"');
  expect(ld).toContain('"reviewCount":1');
  await page.goto("/kategori/kirtasiye");
  // Scoped to the visible <main>: while the streaming boundary is revealed, React keeps a hidden copy of the
  // server-rendered cards (now including their rating) beside the loading skeleton for a moment.
  const listing = page.getByRole("main");
  await expect(listing.getByLabel("Puan 4,0 (1)")).toBeVisible();
  // A product without reviews shows no rating on its card.
  expect(await listing.getByLabel(/^Puan /).count()).toBe(1);
  // The rating is part of the server-rendered HTML (no script runs for a plain request): stars on first paint.
  for (const route of ["/kategori/kirtasiye", "/arama?q=defter", "/"]) {
    const html = await (await page.request.get(route)).text();
    expect(html, route).toContain("Puan 4,0 (1)");
  }

  // 320px: no horizontal scroll on the product page with the review section.
  await page.setViewportSize({ width: 320, height: 800 });
  await page.goto(`/urun/${SLUG}`);
  await expect(section).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(320);

  // Fully refunded line: the review leaves the public list and the average.
  sql(`insert into payment_refunds(refund_key,idempotency_key,fingerprint,kind,order_id,amount,merchandise_amount,shipping_amount,currency,reason,status)
    select 'rf-${unique()}','rf-idem-${unique()}',repeat('a',64),'GOODWILL',order_id,10,10,0,'TRY','test','SUCCEEDED' from product_reviews limit 1`);
  sql(`insert into payment_refund_lines(refund_id,order_id,line_no,quantity,amount)
    select (select max(id) from payment_refunds), order_id, line_no, 1, 10 from product_reviews limit 1`);
  await page.goto(`/urun/${SLUG}`);
  await expect(section.getByText("Kağıt kalitesi gayet iyi")).toHaveCount(0);
  expect(await page.content()).not.toContain("aggregateRating");
  await page.goto("/hesabim#degerlendirmelerim");
  await expect(page.getByRole("region", { name: "Değerlendirmelerim" }).getByText("puana sayılmıyor")).toBeVisible();

  sql("delete from product_reviews");
});
