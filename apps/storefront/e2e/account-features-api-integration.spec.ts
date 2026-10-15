import { expect, test, type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation (JSON-LD, hydration).
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

// Browser coverage for account features that only work against a real API (preview mode, CI job
// "catalog-integration"): account security, stock alerts, product questions. The demo payment flow
// needs the demo provider and runs in its own CI step (PAYMENT_PROVIDER=fake, CI job only).
// Titles contain "customer account" so the job's --grep picks them up.

const apiOnly = process.env.STOREFRONT_CATALOG_SOURCE !== "api";
const unique = () => `${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`;

async function signUp(page: Page, email: string, password: string) {
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();
  await expect(page).toHaveURL(/\/hesabim\?new=1/);
}

async function signIn(page: Page, email: string, password: string) {
  await page.goto("/hesap/giris");
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Giriş yap" }).click();
}

test("customer account registration answers the same for an address that already has an account", async ({ page, browser, baseURL }) => {
  test.skip(apiOnly, "Runs only in the API integration job.");
  const email = `browser-dup-${unique()}@example.test`;
  const password = "DuplicatePass-123";
  await signUp(page, email, password);

  // A second visitor registers the same address: no error, no account data, same neutral copy.
  const other = await browser.newContext({ baseURL });
  const second = await other.newPage();
  await second.goto("/hesap/giris");
  await second.getByRole("button", { name: "Üye ol", exact: true }).click();
  await second.getByLabel("E-posta").fill(email);
  await second.getByLabel("Parola").fill("SomeoneElse-456");
  await second.getByRole("button", { name: "Hesap oluştur" }).click();
  await expect(second.getByText("Doğrulama bağlantısı e-postana gönderildi.")).toBeVisible();
  await expect(second.getByText(/zaten|mevcut|already/i).first()).toHaveCount(0);
  await other.close();
});

test("customer account security: profile, export, sessions, password change and deletion", async ({ page, browser, baseURL }) => {
  test.skip(apiOnly, "Runs only in the API integration job.");
  const email = `browser-sec-${unique()}@example.test`;
  const password = "SecurityPass-123";
  const newPassword = "SecurityPass-456-new";

  await signUp(page, email, password);
  const security = page.getByRole("region", { name: "Güvenlik ve kişisel veriler" });
  await expect(security).toBeVisible();

  // Profile: a malformed phone is refused in the browser, a valid one is stored.
  await security.getByLabel("Profil adı soyadı").fill("Güvenlik Testi");
  await security.getByLabel("Cep numarası (+90 sonrası 10 hane)").fill("1234567890");
  await security.getByRole("button", { name: "Profili kaydet" }).click();
  // The native pattern check stops the submit before any request is made.
  expect(await security.getByLabel("Cep numarası (+90 sonrası 10 hane)").evaluate((el) => (el as HTMLInputElement).validity.patternMismatch)).toBe(true);
  await expect(security.getByText("Profil bilgilerin kaydedildi.")).toHaveCount(0);
  await security.getByLabel("Cep numarası (+90 sonrası 10 hane)").fill("5550001234");
  await security.getByRole("button", { name: "Profili kaydet" }).click();
  await expect(security.getByText("Profil bilgilerin kaydedildi.")).toBeVisible();

  // Data export downloads a JSON file with the account data and no credentials.
  const [download] = await Promise.all([
    page.waitForEvent("download"),
    security.getByRole("button", { name: "Verilerimi indir (JSON)" }).click(),
  ]);
  expect(download.suggestedFilename()).toBe("29harf-verilerim.json");
  const exported = await (await import("node:fs/promises")).readFile((await download.path())!, "utf8");
  expect(exported).toContain(email);
  expect(exported.toLowerCase()).not.toContain("password");
  await expect(security.getByText("Verilerin indirildi.")).toBeVisible();

  // Sessions: a second device shows up and "close all other sessions" ends it.
  const other = await browser.newContext({ baseURL });
  const otherPage = await other.newPage();
  await signIn(otherPage, email, password);
  await expect(otherPage).toHaveURL("/hesabim");
  await page.reload();
  const sessions = security.getByRole("list").filter({ has: page.getByText("Bu cihaz") });
  await expect(sessions.getByRole("listitem")).toHaveCount(2);
  await expect(sessions.getByText("Bu cihaz", { exact: true })).toHaveCount(1);
  await security.getByRole("button", { name: "Diğer tüm cihazlardaki oturumları kapat" }).click();
  await expect(security.getByText("1 diğer oturum kapatıldı.")).toBeVisible();
  await expect(sessions.getByRole("listitem")).toHaveCount(1);
  await otherPage.goto("/hesabim");
  await expect(otherPage).toHaveURL(/\/hesap\/giris/);

  // Password change: validation first, then success; the other device is signed out again.
  const form = security.locator("form", { has: page.getByRole("heading", { name: "Parolayı değiştir" }) });
  await form.getByLabel("Mevcut parola").fill(password);
  await form.getByLabel("Yeni parola (tekrar)").fill("farkli-parola-789");
  await form.getByLabel("Yeni parola (en az 10 karakter)").fill(newPassword);
  await form.getByRole("button", { name: "Parolayı değiştir" }).click();
  await expect(form.getByText("Yeni parola alanları aynı değil.")).toBeVisible();
  await form.getByLabel("Yeni parola (tekrar)").fill(newPassword);

  await signIn(otherPage, email, password);
  await expect(otherPage).toHaveURL("/hesabim");
  await form.getByRole("button", { name: "Parolayı değiştir" }).click();
  await expect(form.getByText("Parolan değiştirildi. Diğer cihazlardaki oturumlar kapatıldı.")).toBeVisible();
  await expect(page).toHaveURL(/\/hesabim/);
  await otherPage.goto("/hesabim");
  await expect(otherPage).toHaveURL(/\/hesap\/giris/);
  // The old password no longer works, the new one does.
  await signIn(otherPage, email, password);
  await expect(otherPage.locator(".account-message")).toHaveText(/.+/);
  await expect(otherPage).toHaveURL(/\/hesap\/giris/);
  await other.close();

  // Deletion needs the password and signs the customer out.
  await security.getByRole("button", { name: "Hesabımı sil…" }).click();
  const dialog = page.getByRole("dialog", { name: "Hesabını silmek istediğine emin misin?" });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("Onay için parolan").fill("yanlis-parola-000");
  await dialog.getByRole("button", { name: /Hesabımı kalıcı olarak sil|Hesabı sil|Sil/ }).click();
  await expect(dialog.getByRole("alert")).toBeVisible();
  await expect(page).toHaveURL(/\/hesabim/);
  await dialog.getByLabel("Onay için parolan").fill(newPassword);
  await dialog.getByRole("button", { name: /Hesabımı kalıcı olarak sil|Hesabı sil|Sil/ }).click();
  await expect(page).toHaveURL("/");
  await signIn(page, email, newPassword);
  await expect(page).toHaveURL(/\/hesap\/giris/);
});

test("customer account stock alert for a sold-out variant can be set and cancelled", async ({ page }) => {
  test.skip(apiOnly, "Runs only in the API integration job.");
  const email = `browser-alert-${unique()}@example.test`;

  // Signed out: the button is a login link that returns to the product.
  await page.goto("/urun/daily-grid-defter");
  const picker = page.getByLabel("Ürün seçeneği");
  const soldOut = await picker.locator("option", { hasText: "Tükendi" }).first().getAttribute("value");
  expect(soldOut).toBeTruthy();
  await picker.selectOption(soldOut!);
  await expect(page.getByRole("button", { name: "Stokta yok" }).first()).toBeDisabled();
  const loginLink = page.getByRole("link", { name: "Gelince haber ver" });
  await expect(loginLink).toHaveAttribute("href", /\/hesap\/giris\?next=%2Furun%2Fdaily-grid-defter/);

  await signUp(page, email, "AlertPass-12345");
  await page.goto("/urun/daily-grid-defter");
  await page.getByLabel("Ürün seçeneği").selectOption(soldOut!);
  const subscribe = page.getByRole("button", { name: "Gelince haber ver" });
  await expect(subscribe).toHaveAttribute("aria-pressed", "false");
  await subscribe.click();
  await expect(page.getByText("Ürün tekrar stoğa girdiğinde e-posta ile haber vereceğiz.")).toBeVisible();
  const cancel = page.getByRole("button", { name: "Stok haberini iptal et" });
  await expect(cancel).toHaveAttribute("aria-pressed", "true");

  // The subscription survives a reload and shows up in the account.
  await page.reload();
  await page.getByLabel("Ürün seçeneği").selectOption(soldOut!);
  await expect(page.getByRole("button", { name: "Stok haberini iptal et" })).toBeVisible();
  await page.goto("/hesabim#stok-habercilerim");
  const section = page.getByRole("region", { name: "Stok habercilerim" });
  await expect(section.getByRole("link", { name: "Daily Grid Spiralli Defter" })).toBeVisible();
  await section.getByRole("button", { name: "Haberi iptal et" }).click();
  await expect(section.getByText(/stok haberi iptal edildi/)).toBeVisible();
  await expect(section.getByText("Aktif stok haberin yok.")).toBeVisible();

  // Cancelled from the product page too.
  await page.goto("/urun/daily-grid-defter");
  await page.getByLabel("Ürün seçeneği").selectOption(soldOut!);
  await expect(page.getByRole("button", { name: "Gelince haber ver" })).toHaveAttribute("aria-pressed", "false");
});

test("customer account product question is validated, held for moderation and listed under Sorularım", async ({ page }) => {
  test.skip(apiOnly, "Runs only in the API integration job.");
  const email = `browser-qa-${unique()}@example.test`;

  await page.goto("/urun/daily-grid-defter");
  const qa = page.getByRole("region", { name: "Soru & Cevap" });
  await expect(qa).toBeVisible();
  await expect(qa.getByRole("link", { name: "Giriş yap ve soru sor" })).toHaveAttribute("href", /\/hesap\/giris\?next=/);

  await signUp(page, email, "QuestionPass-12345");
  await page.goto("/urun/daily-grid-defter");
  const ask = page.getByRole("region", { name: "Soru & Cevap" });
  const box = ask.getByLabel("Ürünle ilgili sorun");
  const submit = ask.getByRole("button", { name: "Soruyu gönder" });
  await expect(submit).toBeEnabled();

  await box.fill("Kısa");
  await submit.click();
  await expect(ask.getByRole("alert").filter({ hasText: "en az 10 karakter" })).toBeVisible();
  await box.fill("Detayları www.ornek-site.com adresinde, bakar mısınız?");
  await submit.click();
  await expect(ask.getByRole("alert").filter({ hasText: "web adresi" })).toBeVisible();

  const question = `Bu defterin kağıt gramajı kaç ${unique()}?`;
  await box.fill(question);
  await submit.click();
  await expect(ask.getByText("Sorunuz incelendikten sonra yayımlanacak.")).toBeVisible();
  await expect(box).toHaveValue("");
  // Pending questions are not public.
  await page.reload();
  await expect(page.getByRole("region", { name: "Soru & Cevap" }).getByText(question)).toHaveCount(0);

  await page.goto("/hesabim#sorularim");
  const mine = page.getByRole("region", { name: "Sorularım" });
  await expect(mine.getByText(question)).toBeVisible();
  await expect(mine.getByText("İnceleniyor")).toBeVisible();
});

test("customer account demo payment: success, failure retry and cancellation", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api" || process.env.PAYMENT_PROVIDER !== "fake",
    "Needs the API running with PAYMENT_PROVIDER=fake (own CI step; never production).");
  const email = `browser-pay-${unique()}@example.test`;
  await signUp(page, email, "PaymentPass-12345");
  await page.getByLabel("Ad soyad").fill("Ödeme Testi");
  await page.getByLabel("Telefon").fill("+90 555 000 3030");
  await page.getByLabel("Adres", { exact: true }).fill("Demo Mahallesi 30");
  await page.getByLabel("İlçe").fill("Konak");
  await page.getByLabel("Şehir").fill("İzmir");
  await page.getByLabel("Posta kodu").fill("35000");
  await page.getByRole("button", { name: "Adresi kaydet" }).click();
  await expect(page.getByText("Ödeme Testi")).toBeVisible();

  async function reachDemoPayment() {
    await page.goto("/urun/daily-grid-defter");
    await page.getByRole("button", { name: "Sepete ekle" }).first().click();
    await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();
    await page.goto("/sepet");
    await page.getByRole("link", { name: "Teslimat ve ödemeye geç" }).click();
    await expect(page).toHaveURL("/odeme");
    await page.getByRole("button", { name: "Teslimata devam et" }).click();
    await expect(page.getByRole("heading", { name: "Teslimat ve kupon" })).toBeVisible();
    await page.getByRole("button", { name: "Ödeme adımına geç" }).click();
    await expect(page.getByRole("heading", { name: "Ödeme öncesi son kontrol" })).toBeVisible();
    await page.getByRole("checkbox").check();
    await page.getByRole("button", { name: "Koşulları sunucuda onayla" }).click();
    await expect(page.getByText("Checkout doğrulaması tamamlandı.")).toBeVisible();
    await expect(page.getByText("Demo ödeme — gerçek para çekilmez").first()).toBeVisible();
    await page.getByRole("button", { name: "Demo ödemeye geç" }).click();
    await expect(page).toHaveURL(/\/odeme\/demo\?siparis=/);
    await expect(page.getByRole("heading", { name: "Demo ödeme", level: 1 })).toBeVisible();
    await expect(page.getByRole("button", { name: "Ödemeyi başarılı say" })).toBeEnabled();
  }

  // Failure first: the order is not paid, and the customer can retry.
  await reachDemoPayment();
  await page.getByRole("button", { name: "Ödemeyi reddet" }).click();
  await expect(page).toHaveURL(/\/odeme\/sonuc\?siparis=/);
  await expect(page.getByRole("heading", { name: "Ödeme durumu" })).toBeVisible();
  await expect(page.getByText("Ödeme tamamlanamadı.")).toBeVisible();
  await expect(page.getByText("Ödemeniz alındı, siparişiniz ödendi.")).toHaveCount(0);

  await page.getByRole("button", { name: "Ödemeyi tekrar dene" }).click();
  await expect(page).toHaveURL(/\/odeme\/demo\?siparis=/);
  await page.getByRole("button", { name: "Ödemeyi başarılı say" }).click();
  await expect(page).toHaveURL(/\/odeme\/sonuc\?siparis=/);
  // Only the backend's PAID status shows "ödendi" (the result page polls until the webhook is applied).
  await expect(page.getByText("Ödemeniz alındı, siparişiniz ödendi.")).toBeVisible({ timeout: 20_000 });
  await expect(page.getByText("Ödeme tamamlanamadı.")).toHaveCount(0);

  // Cancellation on a second order.
  await reachDemoPayment();
  await page.getByRole("button", { name: "Ödemeden vazgeç" }).click();
  await expect(page.getByText("Ödeme iptal edildi.")).toBeVisible();
});
