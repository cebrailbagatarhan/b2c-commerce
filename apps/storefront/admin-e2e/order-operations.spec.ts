import {expect,test} from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });
for(const width of [320,1440]) test(`order details and return decisions at ${width}px`,async({page})=>{
 let noteCount=0;let assigned=false;let returnStatus="SUBMITTED";let version=0;let fail=true;
 const request=()=>({returnKey:"ret_test",orderKey:"ord_test",reason:"DAMAGED",comment:"Test müşteri açıklaması",status:returnStatus,version,refundStatus:returnStatus==="RECEIVED"?"WAITING_PROVIDER":"NOT_STARTED",refundEnabled:false,createdAt:"2026-09-28T10:00:00Z",lines:[{lineNo:1,productName:"Test ürün",skuCode:"SKU-01",quantity:1}],events:[{status:returnStatus,actorType:"STAFF",message:"Test durum kaydı",createdAt:"2026-09-28T10:00:00Z"}]});
 await page.route("**/api/csrf",r=>r.fulfill({json:{token:"test-only"}}));
 await page.route("**/api/admin/**",async r=>{const path=new URL(r.request().url()).pathname;
  if(path.endsWith("auth/me"))return r.fulfill({json:{id:1,email:"staff@example.test",roles:["SUPPORT"]}});
  if(path.endsWith("/assignment")){assigned=true;return r.fulfill({json:{}});}
  if(path.endsWith("/notes")){noteCount++;expect(r.request().postDataJSON().requestKey).toMatch(/^[a-f0-9-]{36}$/);return r.fulfill({json:{}});}
  if(path.endsWith("/transition")){if(fail){fail=false;return r.fulfill({status:409,json:{error:"Talep değişti. Sayfayı yenileyin."}});}const body=r.request().postDataJSON();expect(body.version).toBe(version);returnStatus=body.status;version++;return r.fulfill({json:request()});}
  if(path.endsWith("/returns/ret_test/refund"))return r.fulfill({json:{returnKey:"ret_test",orderKey:"ord_test",returnStatus,eligible:true,message:null,providerEnabled:false,currency:"TRY",capturedAmount:100,refundedAmount:0,remainingCap:100,shippingGross:0,shippingRefunded:false,includeShipping:false,merchandiseTotal:50,shippingTotal:0,total:50,exceedsCap:false,requiresApproval:false,approvalThreshold:1000,lines:[{lineNo:1,productName:"Test ürün",skuCode:"SKU-01",orderedQuantity:2,lineGross:100,returnQuantity:1,refundedQuantity:0,remainingQuantity:1,refundableAmount:50}],refunds:[]}});
  if(path.endsWith("/returns/ret_test"))return r.fulfill({json:request()});
  if(path.endsWith("/orders/ord_test"))return r.fulfill({json:{customerEmail:"customer@example.test",detail:{order:{orderKey:"ord_test",status:"PAID",fulfilmentStatus:"DELIVERED",grandTotal:100,createdAt:"2026-09-28T10:00:00Z"},lines:[{lineNo:1,productName:"Test ürün",skuCode:"SKU-01",quantity:2,gross:100,saleUnit:"KUTU",packageQuantity:12}],events:[],shipments:[],invoice:{message:"Fatura düzenlenmedi."}},addresses:{shipping:{recipientName:"Test Müşteri",city:"İzmir"},billing:{recipientName:"Test Müşteri",city:"İzmir"}},assignment:{staffId:assigned?1:null,email:assigned?"staff@example.test":null,version:assigned?1:0},notes:noteCount?[{id:1,body:"Paket kontrol edilecek.",staffEmail:"staff@example.test",createdAt:"2026-09-28T10:00:00Z"}]:[],payments:[],returns:{requests:[request()]}}});
  return r.fulfill({status:404});
 });
 await page.setViewportSize({width,height:900});await page.goto("/siparisler/ord_test");
 await expect(page.getByRole("heading",{name:"ord_test",exact:true})).toBeVisible();
 await expect(page.getByRole("cell",{name:/2.*12'li kutu/})).toBeVisible(); // order-time sale unit snapshot
 await page.getByRole("button",{name:"Üzerime al",exact:true}).click();await expect(page.getByRole("button",{name:"Sorumluluğu bırak"})).toBeVisible();
 await page.getByLabel("İç not",{exact:true}).fill("Paket kontrol edilecek.");await page.getByRole("button",{name:"Not ekle"}).click();await expect(page.locator(".ops-timeline").getByText("Paket kontrol edilecek.",{exact:true})).toBeVisible();expect(noteCount).toBe(1);
 expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
 await page.evaluate(()=>window.scrollTo({top:0,behavior:"instant"}));await page.screenshot({path:`test-results/order-details-${width}.png`,fullPage:true});
 await page.getByRole("link",{name:"ret_test",exact:true}).click();await expect(page.getByRole("heading",{name:"ret_test",exact:true})).toBeVisible();
 await expect(page.getByRole("heading",{name:"Para iadesi"})).toHaveCount(0);
 await page.getByRole("button",{name:"Durumu kaydet"}).click();await expect(page.locator(".admin-alert[role=alert]")).toContainText("Talep değişti");
 await page.getByRole("button",{name:"Güncel kaydı yükle"}).click();await page.getByRole("button",{name:"Durumu kaydet"}).click();await expect(page.getByLabel("Yeni durum")).toHaveValue("RECEIVED");
 await page.getByRole("button",{name:"Durumu kaydet"}).click();await expect(page.getByText("Ürünler teslim alındı; para iadesi sağlayıcı bağlantısını bekliyor.")).toBeVisible();await expect(page.getByLabel("Yeni durum")).toHaveCount(0);
 await expect(page.getByRole("heading",{name:"Para iadesi"})).toBeVisible();await expect(page.getByText("ödemesi sağlayıcısı henüz bağlı değil")).toBeVisible();await expect(page.getByRole("button",{name:"Para iadesini talep et"})).toBeDisabled();
 expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
 await page.evaluate(()=>window.scrollTo({top:0,behavior:"instant"}));await page.screenshot({path:`test-results/return-details-${width}.png`,fullPage:true});
});

test("content staff cannot read order or return details",async({page})=>{
 let reads=0;await page.route("**/api/admin/**",r=>{if(new URL(r.request().url()).pathname.endsWith("auth/me"))return r.fulfill({json:{id:1,email:"content@example.test",roles:["CONTENT"]}});reads++;return r.fulfill({status:403});});
 for(const url of ["/siparisler/ord_test","/iadeler/ret_test"]){await page.goto(url);await expect(page.getByRole("heading",{name:"Bu sayfaya erişiminiz yok"})).toBeVisible();}expect(reads).toBe(0);
});
