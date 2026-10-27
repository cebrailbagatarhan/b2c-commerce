import {expect,test} from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });
for(const width of [320,1440])test(`customer return request and withdrawal at ${width}px`,async({page})=>{
 let created=false;let withdrawn=false;let attempts=0;let requestKey="";
 const context=()=>({eligible:true,message:"Talebiniz incelenecek. Talep açılması para iadesi yapmaz.",lines:[{lineNo:1,productName:"Test ürün",skuCode:"SKU-01",orderedQuantity:2,availableQuantity:created&&!withdrawn?1:2}],requests:created?[{returnKey:"ret_test",status:withdrawn?"WITHDRAWN":"SUBMITTED",version:withdrawn?1:0,reason:"DAMAGED",comment:"Test açıklaması",refundStatus:"NOT_STARTED",lines:[{lineNo:1,productName:"Test ürün",quantity:1}],events:[{status:withdrawn?"WITHDRAWN":"SUBMITTED",message:withdrawn?"Talep geri çekildi.":"İade talebi alındı.",createdAt:"2026-09-28T10:00:00Z"}]}]:[]});
 await page.route("**/api/account/csrf",r=>r.fulfill({json:{token:"test-only"}}));
 await page.route("**/api/account/orders/ord_test/returns**",r=>{
  if(r.request().method()==="GET")return r.fulfill({json:context()});
  if(new URL(r.request().url()).pathname.endsWith("withdraw")){expect(r.request().postDataJSON().version).toBe(0);withdrawn=true;return r.fulfill({json:{}});}
  const body=r.request().postDataJSON();attempts++;expect(body.lines).toEqual([{lineNo:1,quantity:1}]);
  if(attempts===1){requestKey=body.requestKey;return r.fulfill({status:503,json:{error:"Geçici hata, tekrar deneyin."}});}
  expect(body.requestKey).toBe(requestKey);created=true;return r.fulfill({json:{}});
 });
 await page.setViewportSize({width,height:900});await page.goto("/hesabim/siparis/ord_test/iade");
 await expect(page.getByRole("heading",{name:"İade taleplerim"})).toBeVisible();await page.getByLabel("İade nedeni",{exact:true}).selectOption("DAMAGED");
 await page.getByRole("button",{name:"İade talebi gönder"}).click();await expect(page.locator(".account-message[role=alert]")).toContainText("en az bir");expect(attempts).toBe(0);
 await page.getByLabel("Test ürün iade adedi").fill("3");await page.getByRole("button",{name:"İade talebi gönder"}).click();expect(attempts).toBe(0);
 await page.getByLabel("Test ürün iade adedi").fill("1");await page.getByLabel("Açıklama",{exact:true}).fill("Test açıklaması");
 await page.getByRole("button",{name:"İade talebi gönder"}).click();await expect(page.locator(".account-message[role=alert]")).toContainText("Geçici hata");
 await page.getByRole("button",{name:"İade talebi gönder"}).click();await expect(page.getByRole("heading",{name:"İnceleme bekliyor"})).toBeVisible();
 expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
 await page.evaluate(()=>window.scrollTo({top:0,behavior:"instant"}));await page.screenshot({path:`test-results/customer-returns-${width}.png`,fullPage:true});
 await page.getByRole("button",{name:"Talebi geri çek"}).click();await expect(page.getByRole("heading",{name:"Geri çekildi"})).toBeVisible();await expect(page.getByRole("button",{name:"Talebi geri çek"})).toHaveCount(0);
});
