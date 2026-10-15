import { expect, test } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation (JSON-LD, hydration).
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });

test("DB to API to storefront catalog integration", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in N07 API integration job.");

  await page.setViewportSize({ width: 1280, height: 900 });
  await page.goto("/");
  await expect(page.getByText("Test mağazası")).toBeVisible();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 3 }).first()).toBeVisible();
  await expect(page.getByRole("heading", { name: "Compact TR Klavye", level: 3 }).first()).toBeVisible();
  await expect(page.getByText("Yayın Dışı N07 Ürün")).toHaveCount(0);

  await page.goto("/kategori/kirtasiye");
  await expect(page.getByRole("heading", { name: "Kırtasiye" })).toBeVisible();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 3 }).first()).toBeVisible();
  await expect(page.getByText("Yayın Dışı N07 Ürün")).toHaveCount(0);

  await page.getByRole("link", { name: /daily grid spiralli defter ürününü incele/i }).first().click();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter" })).toBeVisible();
  await expect(page.getByText("Bu ortamda alışveriş akışını deneyebilirsiniz; gerçek ödeme alınmaz.", { exact: true })).toBeVisible();
  await expect(page.locator("body")).not.toContainText("fiyat1");
  await expect(page.locator("body")).not.toContainText("b2b_price");

  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();
  await page.goto("/sepet");
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 2 })).toBeVisible();

  await page.screenshot({ path: "test-results/n07-db-api-storefront.png", fullPage: true });

  await page.goto("/arama?q=Daily&category=kirtasiye&maxPrice=500&sort=relevance");
  await expect(page.getByText(/Ürün adı, kategori ve fiyat aralığıyla/i)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 3 })).toBeVisible();
  await expect(page.getByText("Yayın Dışı N07 Ürün")).toHaveCount(0);
  await expect(page.locator("body")).not.toContainText("b2b_price");
  await page.screenshot({ path: "test-results/n08-search-sql-fallback.png", fullPage: true });
});


test("customer account address favorite and logout integration", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");

  const email = "browser-n09@example.test";
  const password = "BrowserPass-123";

  await page.goto("/hesap/giris");
  await expect(page.getByRole("heading", { name: /Adreslerini ve favorilerini/i })).toBeVisible();
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();

  await expect(page).toHaveURL(/\/hesabim\?new=1/);
  await expect(page.getByText(email)).toBeVisible();

  await page.getByLabel("Ad soyad").fill("N09 Browser Kullanıcı");
  await page.getByLabel("Telefon").fill("+90 555 000 0909");
  await page.getByLabel("Adres", { exact: true }).fill("Test Mahallesi 29");
  await page.getByLabel("İlçe").fill("Konak");
  await page.getByLabel("Şehir").fill("İzmir");
  await page.getByLabel("Posta kodu").fill("35000");
  await page.getByRole("button", { name: "Adresi kaydet" }).click();
  await expect(page.getByText("N09 Browser Kullanıcı")).toBeVisible();
  await expect(page.getByText("Varsayılan teslimat", { exact: true })).toBeVisible();

  await page.goto("/urun/daily-grid-defter");
  const favorite = page.getByRole("button", { name: /Favorilere ekle|Favorilerde/ }).first();
  await favorite.click();
  await expect(page.getByRole("button", { name: /Favorilerden çıkar|Favorilerde/ }).first()).toBeVisible();

  await page.goto("/hesabim#favoriler");
  await expect(page.getByRole("link", { name: "Daily Grid Spiralli Defter" })).toBeVisible();

  await page.screenshot({ path: "test-results/n09-customer-account.png", fullPage: true });

  await page.getByRole("button", { name: "Çıkış yap" }).click();
  await expect(page).toHaveURL("/");
  await page.goto("/hesabim");
  await expect(page).toHaveURL(/\/hesap\/giris/);
});


test("server cart persists across reload and guest login merge is idempotent", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");

  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto("/urun/daily-grid-defter");
  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();
  await page.goto("/sepet");
  await expect(page.getByRole("heading", { name: "Daily Grid Spiralli Defter", level: 2 })).toBeVisible();
  await page.getByRole("button", { name: /daily grid spiralli defter adedini artır/i }).click();
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");

  await page.reload();
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");
  await expect(page.getByText(/2 ×/)).toBeVisible();

  const email = "browser-n11@example.test";
  const password = "BrowserCartPass-123";
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();

  await expect(page).toHaveURL(/\/hesabim\?new=1/);
  await page.goto("/sepet");
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");
  await expect(page.getByText(/2 ×/)).toBeVisible();

  await page.goto("/hesabim");
  await page.getByRole("button", { name: "Çıkış yap" }).click();
  await expect(page).toHaveURL("/");

  await page.goto("/hesap/giris");
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Giriş yap" }).click();
  await expect(page).toHaveURL("/hesabim");

  await page.goto("/sepet");
  await expect(page.locator(".cart-heading > strong")).toHaveText("2 ürün");
  await expect(page.getByText(/2 ×/)).toBeVisible();
  await page.screenshot({ path: "test-results/n11-server-cart.png", fullPage: true });
});


test("checkout flow validates address delivery terms and keeps real payment closed", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");

  await page.setViewportSize({ width: 390, height: 844 });

  const email = "browser-n12@example.test";
  const password = "BrowserCheckoutPass-123";
  await page.goto("/hesap/giris");
  await page.getByRole("button", { name: "Üye ol", exact: true }).click();
  await page.getByLabel("E-posta").fill(email);
  await page.getByLabel("Parola").fill(password);
  await page.getByRole("button", { name: "Hesap oluştur" }).click();
  await expect(page).toHaveURL(/\/hesabim\?new=1/);

  await page.getByLabel("Ad soyad").fill("N12 Browser Kullanıcı");
  await page.getByLabel("Telefon").fill("+90 555 000 1212");
  await page.getByLabel("Adres", { exact: true }).fill("Checkout Mahallesi 12");
  await page.getByLabel("İlçe").fill("Konak");
  await page.getByLabel("Şehir").fill("İzmir");
  await page.getByLabel("Posta kodu").fill("35000");
  await page.getByRole("button", { name: "Adresi kaydet" }).click();
  await expect(page.getByText("N12 Browser Kullanıcı")).toBeVisible();

  await page.goto("/urun/daily-grid-defter");
  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();

  await page.goto("/sepet");
  await page.getByRole("link", { name: "Teslimat ve ödemeye geç" }).click();
  await expect(page).toHaveURL("/odeme");
  await expect(page.getByRole("heading", { name: /Siparişini tamamlamadan önce/i })).toBeVisible();

  await page.getByRole("radio", { name: "Kurumsal", exact: true }).check();
  await page.getByLabel("Ticari unvan").fill("29 Harf Test Şirketi");
  await page.getByLabel("Vergi dairesi", { exact: true }).fill("Test Vergi Dairesi");
  await page.getByLabel("Vergi / T.C. kimlik numarası").fill("0123456789");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  await page.screenshot({ path: "test-results/invoice-checkout-mobile.png", fullPage: true });
  await page.getByRole("button", { name: "Teslimata devam et" }).click();

  await expect(page.getByRole("heading", { name: "Teslimat ve kupon" })).toBeVisible();

  const persisted = await (await page.request.get("/api/checkout")).json();
  expect(persisted.billingProfile).toEqual({ type: "BUSINESS", companyName: "29 Harf Test Şirketi", taxOffice: "Test Vergi Dairesi", taxId: "0123456789" });
  await page.getByRole("button", { name: "Ödeme adımına geç" }).click();
  await expect(page.getByRole("heading", { name: "Ödeme öncesi son kontrol" })).toBeVisible();
  await expect(page.getByText("Teslim tarihi henüz sağlayıcıdan alınmıyor.")).toHaveCount(0);

  await page.getByRole("checkbox").check();
  await page.getByRole("button", { name: "Koşulları sunucuda onayla" }).click();
  await expect(page.getByText("Checkout doğrulaması tamamlandı.")).toBeVisible();
  await expect(page.getByRole("button", { name: "Gerçek ödeme henüz kapalı" })).toBeDisabled();

  await page.screenshot({ path: "test-results/n12-checkout-mobile.png", fullPage: true });
});

test("DB to API to storefront discovery comparison and collections", async ({ page }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Requires isolated CI database.");
  await page.setViewportSize({ width: 390, height: 950 });
  await page.goto("/firsatlar");
  await expect(page.getByRole("heading", { name: "N25 Haftanın kırtasiye seçkisi" })).toBeVisible();
  await expect(page.getByText("N25 Gizli koleksiyon")).toHaveCount(0);
  await page.getByRole("heading", { name: "N25 Haftanın kırtasiye seçkisi" }).getByRole("link").click();
  await expect(page.getByText("Yayın Dışı N07 Ürün")).toHaveCount(0);
  await page.getByRole("button", { name: "Daily Grid Spiralli Defter: karşılaştırmaya ekle", exact: true }).click();
  await page.getByRole("button", { name: "N25 Çizgili Defter: karşılaştırmaya ekle", exact: true }).click();
  await page.getByRole("link", { name: "Karşılaştırma (2/4)" }).click();
  await expect(page.getByRole("row", { name: /Kağıt boyutu/ })).toContainText("A5");
  await expect(page.getByRole("row", { name: /Kağıt boyutu/ })).toContainText("A4");
  await page.getByLabel("Varyant · Daily Grid Spiralli Defter", { exact: true }).selectOption("large");
  await expect(page.getByRole("row", { name: /Ürün kodu \(SKU\)/ })).toContainText("N25-BUYUK-DEFTER");
  await expect(page.getByRole("row", { name: /Stok durumu/ })).toContainText("Tükendi");
  await expect(page.getByRole("row", { name: /Fiyat \(KDV dahil\)/ })).toContainText("299,90");
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  await page.evaluate(() => window.scrollTo(0, 0));
  await expect.poll(() => page.evaluate(() => window.scrollY)).toBe(0);
  await page.screenshot({ path: "test-results/n25-db-comparison.png", fullPage: true });
  await page.goto("/firsatlar?donem=yakinda");
  await page.getByRole("heading", { name: "N25 Yaklaşan elektronik" }).getByRole("link").click();
  await expect(page.getByText(/Kampanya henüz başlamadı/)).toBeVisible();
  await expect(page.getByRole("heading", { name: "Compact TR Klavye", level: 3 })).toBeVisible();
  await page.goto("/firsatlar/n25-gizli-koleksiyon");
  await expect(page.getByRole("heading", { name: "Bu koleksiyon artık gösterilemiyor" })).toBeVisible();
});

test("DB to API to storefront variant price update invalidates cache and archive hides SKU",async({page,request})=>{
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE!=="api","Requires real PostgreSQL/API.");
  const api="http://127.0.0.1:8081/api/v1";
  const csrf=await(await request.get(`${api}/account/csrf`)).json(),headers={"X-CSRF-Token":csrf.token};
  expect((await request.post(`${api}/admin/auth/login`,{headers,data:{email:"editorial-browser@example.test",password:"EditorialBrowser-Test-1234"}})).ok()).toBeTruthy();
  const slug=`variant-browser-${crypto.randomUUID()}`;
  const created=await request.post(`${api}/admin/catalog/products`,{headers,data:{name:"Varyant doğrulama defteri",slug,description:"Sentetik varyant testi",brandName:"29 Harf",categorySlug:"kirtasiye",skuCode:`SKU-${slug}`,barcode:"00000129",publicPrice:10,stockQuantity:3,vatRate:20,published:true}});
  expect(created.ok()).toBeTruthy();const product=await created.json();
  const path=`${api}/admin/catalog/products/${product.id}/variants`;
  let variant=(await(await request.get(path)).json()).items[0];
  const data=(active:boolean,price:number)=>({version:variant.version,skuCode:variant.skuCode,barcode:variant.barcode,publicPrice:price,stockQuantity:3,vatRate:20,active});
  try{
    await page.setViewportSize({width:390,height:950});await page.goto(`/urun/${slug}`);
    await expect(page.getByRole("heading",{name:"Varyant doğrulama defteri",exact:true})).toBeVisible();
    const saved=await request.put(`${path}/${variant.id}`,{headers,data:data(true,123.45)});
    expect(saved.ok()).toBeTruthy();variant=await saved.json();
    await page.reload();
    await expect(page.getByText(/123,45/).first()).toBeVisible();
    const publicProduct=await(await request.get(`${api}/catalog/products/${slug}`)).json();
    expect(publicProduct.variants[0].publicPrice).toBe(123.45);
    expect(publicProduct.variants[0].barcode).toBe("00000129");
    expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
    await page.screenshot({path:"test-results/n28-variant-db-storefront.png",fullPage:true});
  }finally{
    const latest=await request.get(`${path}/${variant.id}`);variant=await latest.json();
    const archived=await request.put(`${path}/${variant.id}`,{headers,data:data(false,123.45)});
    expect(archived.ok()).toBeTruthy();
    expect((await request.get(`${api}/catalog/products/${slug}`)).status()).toBe(404);
  }
});

test("DB to API to storefront editorial draft publication and product cover",async({page,request})=>{
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE!=="api","Requires real PostgreSQL/API.");
  const api="http://127.0.0.1:8081/api/v1";
  const csrfResponse=await request.get(`${api}/account/csrf`);const csrf=await csrfResponse.json();
  const headers={"X-CSRF-Token":csrf.token};
  expect((await request.post(`${api}/admin/auth/login`,{headers,data:{email:"editorial-browser@example.test",password:"EditorialBrowser-Test-1234"}})).ok()).toBeTruthy();
  const state=await(await request.get(`${api}/admin/editorial`)).json();
  const bytes=Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAFAAAAA8CAIAAAB+RarbAAAAY0lEQVR4nO3PAQ3AIADAMEAmchCGtrv4k71VsM197viT9XXA2wzXGa4zXGe4znCd4TrDdYbrDNcZrjNcZ7jOcJ3hOsN1husM1xmuM1xnuM5wneE6w3WG6wzXGa4zXGe4znDdA+6VAhLOxmiUAAAAAElFTkSuQmCC","base64");
  const upload=await request.post(`${api}/admin/editorial/assets`,{headers,multipart:{file:{name:"category.png",mimeType:"image/png",buffer:bytes}}});expect(upload.ok()).toBeTruthy();
  const asset=await upload.json();
  const photo={assetId:asset.id,alt:"Kırtasiye vitrin fotoğrafı",x:30,y:60};
  const draft={...state.draft,hero:{...state.draft.hero,title:"Şirketimizin yeni vitrini",image:photo},categories:[{slug:"kirtasiye",image:photo}],sections:["categories","hero","featured","stories","daily"]};
  const saved=await request.put(`${api}/admin/editorial`,{headers,data:{version:state.version,draft}});expect(saved.ok()).toBeTruthy();
  await page.goto("/");await expect(page.getByRole("heading",{name:"Şirketimizin yeni vitrini"})).toHaveCount(0);
  expect((await request.get(`${api}/catalog/editorial/assets/${asset.id}`)).status()).toBe(404);
  const published=await request.post(`${api}/admin/editorial/publish`,{headers,data:{version:(await saved.json()).version}});expect(published.ok()).toBeTruthy();
  try{
    for(const width of [390,1440]){
      await page.setViewportSize({width,height:950});await page.goto("/");
      await expect(page.getByRole("heading",{name:"Şirketimizin yeni vitrini"})).toBeVisible();
      await expect(page.locator(".category-shortcut").first()).toHaveAttribute("href","/kategori/kirtasiye");
      const image=page.locator(".category-shortcut").first().locator("img");
      await expect(image).toHaveAttribute("src",`/api/editorial-assets/${asset.id}`);
      await expect.poll(()=>image.evaluate((el:HTMLImageElement)=>el.complete&&el.naturalWidth>0)).toBeTruthy();
      expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
      await page.screenshot({path:`test-results/n27-editorial-db-${width}.png`,fullPage:true});
    }
    await page.goto("/kategori/kirtasiye");await expect(page.getByRole("main").locator(".catalog-heading__photo img")).toHaveAttribute("src",`/api/editorial-assets/${asset.id}`);
    const productPage=await(await request.get(`${api}/admin/catalog/products/search?q=daily-grid-defter`)).json();const p=productPage.items[0];expect(p).toBeTruthy();
    const key=crypto.randomUUID();const productPhoto=await request.post(`${api}/admin/catalog/products/${p.id}/media/append`,{headers,multipart:{file:{name:"product.png",mimeType:"image/png",buffer:bytes},uploadKey:key,altText:"Gerçek ürün test fotoğrafı"}});expect(productPhoto.ok()).toBeTruthy();
    const media=await productPhoto.json();
    try{await page.goto("/urun/daily-grid-defter");await expect(page.locator(`img[src$="/api/v1/catalog/media/${media.id}"]`).first()).toBeVisible();}
    finally{await request.delete(`${api}/admin/catalog/media/${media.id}`,{headers});}
  }finally{
    const latest=await(await request.get(`${api}/admin/editorial`)).json();const restored=await request.put(`${api}/admin/editorial`,{headers,data:{version:latest.version,draft:state.draft}});expect(restored.ok()).toBeTruthy();
    expect((await request.post(`${api}/admin/editorial/publish`,{headers,data:{version:(await restored.json()).version}})).ok()).toBeTruthy();
  }
});

test("server cart concurrent tabs bootstrap one CSRF token and preserve both additions", async ({ page, context }) => {
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE !== "api", "Runs only in API integration job.");
  await page.goto("/urun/daily-grid-defter");
  await page.getByRole("button", { name: "Sepete ekle" }).first().click();
  await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();
  const other = await context.newPage();
  await other.goto("/urun/daily-grid-defter");
  await page.reload();
  await context.clearCookies({ name: "29harf_csrf" });
  let csrfRequests = 0;
  context.on("request", (request) => {
    if (new URL(request.url()).pathname === "/api/account/csrf") csrfRequests++;
  });
  await Promise.all([
    page.getByRole("button", { name: "Sepete ekle" }).first().click(),
    other.getByRole("button", { name: "Sepete ekle" }).first().click(),
  ]);
  await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();
  await expect(other.getByText("Ürün sepetine eklendi.")).toBeVisible();
  expect(csrfRequests).toBe(1);
  await page.goto("/sepet");
  await expect(page.locator(".cart-heading > strong")).toHaveText("3 ürün");
  await other.close();
});

test("DB to API to storefront import new variant category filters and cart selection",async({page,request})=>{
  test.skip(process.env.STOREFRONT_CATALOG_SOURCE!=="api","Requires isolated PostgreSQL/API.");
  const api="http://127.0.0.1:8081/api/v1",csrf=await(await request.get(`${api}/account/csrf`)).json(),headers={"X-CSRF-Token":csrf.token};
  expect((await request.post(`${api}/admin/auth/login`,{headers,data:{email:"editorial-browser@example.test",password:"EditorialBrowser-Test-1234"}})).ok()).toBeTruthy();
  const slug=`workflow-${crypto.randomUUID()}`,sku=`SKU-${slug}`,alternate=`ALT-${slug}`;
  const inspected=await request.post(`${api}/admin/catalog/imports/preview`,{headers,data:[{skuCode:sku,barcode:"",publicPrice:"11.50",stockQuantity:"2",vatRate:"20",name:"Akış doğrulama defteri",slug,categorySlug:"kirtasiye",brandName:"Workflow Browser",description:"Sentetik katalog kabul testi"}]});
  expect(inspected.ok()).toBeTruthy();const preview=await inspected.json();expect(preview.valid).toBe(true);
  expect((await request.get(`${api}/catalog/products/${slug}`)).status()).toBe(404);
  expect((await request.post(`${api}/admin/catalog/imports/${preview.id}/apply`,{headers})).ok()).toBeTruthy();
  expect((await request.post(`${api}/admin/catalog/imports/${preview.id}/apply`,{headers})).ok()).toBeTruthy();
  const found=await(await request.get(`${api}/admin/catalog/products/search?q=${slug}`)).json();const product=found.items[0];expect(product.publicationStatus).toBe("DRAFT");
  const variantPath=`${api}/admin/catalog/products/${product.id}/variants`;
  const optionResponse=await request.post(`${variantPath}/options`,{headers,data:{attributeCode:"browser-color",attributeName:"Renk",optionCode:"blue",optionLabel:"Mavi"}});expect(optionResponse.ok()).toBeTruthy();const option=await optionResponse.json();
  const variantResponse=await request.post(variantPath,{headers,data:{optionIds:[option.id],skuCode:alternate,barcode:"000789",publicPrice:19.75,stockQuantity:3,vatRate:20,active:true}});expect(variantResponse.status()).toBe(201);
  expect((await request.patch(`${api}/admin/catalog/products/${product.id}`,{headers,data:{publicationStatus:"PUBLISHED"}})).ok()).toBeTruthy();
  await page.setViewportSize({width:390,height:950});await page.goto(`/kategori/kirtasiye?brand=workflow-browser&attribute=browser-color%3Ablue`);
  await expect(page.getByRole("heading",{name:"Akış doğrulama defteri",exact:true})).toBeVisible();
  await expect(page.getByRole("combobox",{name:"Marka",exact:true})).toHaveValue("workflow-browser");
  await expect(page.getByRole("heading",{name:"Compact TR Klavye",exact:true})).toHaveCount(0);
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  await page.screenshot({path:"test-results/n30-category-filters.png",fullPage:true});
  await page.goto(`/urun/${slug}`);await page.getByLabel("Ürün seçeneği").selectOption(alternate);
  await expect(page.locator(".product-buy__price strong")).toContainText("19,75");await expect(page.locator(".product-selected-code")).toContainText("000789");
  const cartRequest=page.waitForRequest(r=>r.url().includes("/api/cart/items")&&r.method()==="POST");
  await page.getByRole("button",{name:"Sepete ekle",exact:true}).first().click();expect((await cartRequest).postDataJSON().skuCode).toBe(alternate);
  await expect(page.getByText("Ürün sepetine eklendi.")).toBeVisible();
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  await page.screenshot({path:"test-results/n30-variant-selected.png",fullPage:true});
});
