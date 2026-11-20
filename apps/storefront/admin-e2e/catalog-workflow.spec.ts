import { createRequire } from "node:module";
import { resolve } from "node:path";
import { test,expect,type Page } from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });
const header="skuCode;barcode;publicPrice;stockQuantity;vatRate;name;slug;categorySlug;brandName;description";
async function mock(page:Page){
  const state={writes:0,conflict:false,invalid:false,queueFail:false,rows:[] as Record<string,string>[]};
  await page.route("**/api/csrf",r=>r.fulfill({json:{token:"test-only"}}));
  await page.route("**/api/admin/**",r=>{
    const key=new URL(r.request().url()).pathname.slice(11);
    if(key==="auth/me")return r.fulfill({json:{id:1,email:"workflow@example.test",roles:["CONTENT"]}});
    if(key==="catalog/imports/preview") {state.rows=r.request().postDataJSON();return r.fulfill({json:{id:"preview-one",valid:!state.invalid,status:"PREVIEW",lines:state.rows.map((input,i)=>({row:i+2,action:"CREATE",input,before:{},after:{barcode:input.barcode,publicPrice:input.publicPrice,stockQuantity:input.stockQuantity,vatRate:input.vatRate,saleUnit:input.saleUnit||"ADET",packageQuantity:input.packageQuantity?Number(input.packageQuantity.replace(",",".")).toFixed(3):"1.000"},errors:state.invalid?["Kategori bulunamadı."]:[]}))}});}
    if(key==="catalog/imports/preview-one/apply") {state.writes++;return state.conflict?r.fulfill({status:409,json:{error:"Önizleme değişti; yeni önizleme hazırlayın."}}):r.fulfill({json:{id:"preview-one",valid:true,status:"APPLIED",lines:state.rows.map((input,i)=>({row:i+2,action:"CREATE",input,before:{},after:{},errors:[]}))}});}
    if(key==="work-queue")return state.queueFail?r.fulfill({status:503,json:{error:"İş listesi şu anda yüklenemiyor."}}):r.fulfill({json:{computedAt:"2026-10-02T16:00:00Z",groups:[{key:"photos",title:"Fotoğrafı eksik ürünler",description:"İlk 5 kayıt gösterilir.",count:1,href:"/urunler?quality=MISSING_IMAGE",items:[{label:"Çok uzun isimli renkli çizgili çalışma defteri",href:"/urunler?q=defter"}]},{key:"prices",title:"Satış fiyatı eksik ürünler",description:"Aktif varyantlar",count:0,href:"/urunler",items:[]}]}});
    return r.fulfill({status:404});
  });return state;
}
for(const width of [320,1440]) {
  test(`CSV preview blocks invalid rows and preserves conflict at ${width}px`,async({page})=>{
    const state=await mock(page);await page.setViewportSize({width,height:950});await page.goto("/urunler/aktarim");
    await page.getByLabel("Ürün dosyası").setInputFiles({name:"urunler.csv",mimeType:"text/csv",buffer:Buffer.from(`${header}\n000SKU;0000129;12,50;2;20;Yeni defter;yeni-defter;kirtasiye;Örnek Marka;Açıklama`)});
    state.invalid=true;await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
    await expect(page.getByText("Kategori bulunamadı.")).toBeVisible();await expect(page.getByRole("button",{name:"Onaylanan aktarımı uygula"})).toBeDisabled();expect(state.writes).toBe(0);
    state.invalid=false;await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
    await expect(page.getByText("0000129",{exact:true})).toBeVisible();
    await page.getByRole("checkbox").check();state.conflict=true;await page.getByRole("button",{name:"Onaylanan aktarımı uygula"}).click();
    await expect(page.locator(".catalog-import-screen").getByRole("alert")).toContainText("Önizleme değişti");await expect(page.getByText("Satır 2 · 000SKU")).toBeVisible();
    expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({path:`test-results/import-preview-${width}.png`,fullPage:true});
    state.conflict=false;await page.getByRole("button",{name:"Onaylanan aktarımı uygula"}).click();
    await expect(page.getByRole("status")).toContainText("Aktarım tamamlandı");await expect(page.getByRole("button",{name:"Onaylanan aktarımı uygula"})).toHaveCount(0);
    expect(state.rows[0].barcode).toBe("0000129");
  });
  test(`daily work is actionable and retries at ${width}px`,async({page})=>{
    const state=await mock(page);state.queueFail=true;await page.setViewportSize({width,height:950});await page.goto("/");
    const work=page.getByRole("region",{name:"Günlük iş listesi"});await expect(work.getByRole("alert")).toContainText("yüklenemiyor");
    state.queueFail=false;await work.getByRole("button",{name:"İş listesini yenile"}).click();await expect(work.getByText("Bekleyen iş yok.")).toBeVisible();
    await expect(work.getByRole("link",{name:"İlgili bölümü aç →"}).first()).toHaveAttribute("href","/urunler?quality=MISSING_IMAGE");
    expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
    await page.screenshot({path:`test-results/daily-work-${width}.png`,fullPage:true});
  });
}
const header12=`${header};saleUnit;packageQuantity`;
test("unit columns: template lists them, preview shows them, blank means keep and the old 10-column file still works",async({page})=>{
  const state=await mock(page);await page.goto("/urunler/aktarim");
  const pending=page.waitForEvent("download");await page.getByRole("button",{name:"Excel şablonunu indir"}).click();
  const download=await pending;expect(download.suggestedFilename()).toBe("urun-aktarim-sablonu.xlsx");
  const {Workbook}=createRequire(resolve(__dirname,"../../admin/package.json"))("exceljs");
  const saved=await download.path();const workbook=new Workbook();await workbook.xlsx.readFile(saved);
  expect(workbook.worksheets[0].getRow(1).values).toEqual([undefined,...header12.split(";")]);
  await page.getByText("Şablon sütunları").click();await expect(page.getByText("Aynı barkod iki farklı paket içeriğini temsil edemez")).toBeVisible();

  await page.getByLabel("Ürün dosyası").setInputFiles({name:"urunler.csv",mimeType:"text/csv",buffer:Buffer.from(`${header12}\n000SKU;0000129;12,50;2;20;Yeni defter;yeni-defter;kirtasiye;Örnek Marka;Açıklama;KUTU;12\n000SK2;0000130;1,00;1;20;Tek;tek-urun;kirtasiye;Örnek Marka;;;`)});
  await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
  await expect(page.locator(".import-preview-list article")).toHaveCount(2);
  expect(state.rows[0]).toMatchObject({saleUnit:"KUTU",packageQuantity:"12"});expect(state.rows[1]).toMatchObject({saleUnit:"",packageQuantity:""});
  const first=page.locator(".import-preview-list article").first();
  await expect(first.getByText("Satış birimi")).toBeVisible();await expect(first.getByText("KUTU",{exact:true})).toBeVisible();await expect(first.getByText("12.000",{exact:true})).toBeVisible();
  await expect(page.locator(".import-preview-list article").nth(1).getByText("ADET",{exact:true})).toBeVisible();

  // The earlier 10-column shape is still accepted; the unit fields are then blank (keep existing / ADET,1).
  await page.getByLabel("Ürün dosyası").setInputFiles({name:"eski.csv",mimeType:"text/csv",buffer:Buffer.from(`${header}\n000SKU;0000129;12,50;2;20;Yeni defter;yeni-defter;kirtasiye;Örnek Marka;Açıklama`)});
  await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
  await expect(page.locator(".import-preview-list article")).toHaveCount(1);expect(state.rows[0].saleUnit).toBe("");
  // A wrong column order is refused before anything is sent.
  await page.getByLabel("Ürün dosyası").setInputFiles({name:"yanlis.csv",mimeType:"text/csv",buffer:Buffer.from(`${header};packageQuantity;saleUnit\n000SKU;0000129;12,50;2;20;Yeni;yeni;kirtasiye;Örnek Marka;;;`)});
  await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
  await expect(page.locator(".catalog-import-screen").getByRole("alert")).toContainText("Sütun adları");
});
test("Excel template accepts text codes and rejects numeric barcode",async({page})=>{
  const state=await mock(page);await page.goto("/urunler/aktarim");
  const {Workbook}=createRequire(resolve(__dirname,"../../admin/package.json"))("exceljs");const workbook=new Workbook();const sheet=workbook.addWorksheet("Urunler");sheet.addRow(header.split(";"));sheet.addRow(["000SKU",129,"12.50","2","20","Yeni defter","yeni-defter","kirtasiye","Örnek Marka",""]);
  await page.getByLabel("Ürün dosyası").setInputFiles({name:"urunler.xlsx",mimeType:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",buffer:Buffer.from(await workbook.xlsx.writeBuffer())});await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
  await expect(page.locator(".catalog-import-screen").getByRole("alert")).toContainText("metin olarak girin");expect(state.rows).toHaveLength(0);
  sheet.getCell("B2").value="0000129";
  await page.getByLabel("Ürün dosyası").setInputFiles({name:"urunler.xlsx",mimeType:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",buffer:Buffer.from(await workbook.xlsx.writeBuffer())});await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
  await expect(page.getByText("0000129",{exact:true})).toBeVisible();expect(state.rows[0].skuCode).toBe("000SKU");
});
test("large CSV preview paginates by 50 rows and filters by status and search query without overflow",async({page})=>{
  const state=await mock(page);
  await page.route("**/api/admin/catalog/imports/preview",r=>{
    state.rows=r.request().postDataJSON();
    return r.fulfill({json:{
      id:"preview-large",
      valid:false,
      status:"PREVIEW",
      lines:state.rows.map((input,i)=>({
        row:i+2,
        action:i===119?"UPDATE":"CREATE",
        input,
        before:i===119?{publicPrice:"80.00"}:{},
        after:{barcode:input.barcode,publicPrice:input.publicPrice,stockQuantity:input.stockQuantity,vatRate:input.vatRate,saleUnit:"ADET",packageQuantity:"1.000"},
        errors:i===65?["Kategori bulunamadı."]:[],
      })),
    }});
  });
  await page.setViewportSize({width:320,height:950});
  await page.goto("/urunler/aktarim");
  const csvLines=Array.from({length:120},(_,i)=>`SKU-${String(i+1).padStart(4,"0")};000${i+1000};15,00;3;20;Çizgili Ürün ${i+1};cizgili-urun-${i+1};kirtasiye;Örnek Marka;Açıklama`);
  await page.getByLabel("Ürün dosyası").setInputFiles({name:"buyuk.csv",mimeType:"text/csv",buffer:Buffer.from(`${header}\n${csvLines.join("\n")}`)});
  await page.getByRole("button",{name:"Dosyayı kontrol et"}).click();
  await expect(page.getByRole("heading",{name:"120 satırın önizlemesi"})).toBeVisible();
  await expect(page.getByText("Yeni taslak ürün: 119 · Mevcut SKU güncellemesi: 1 · Hatalı satır: 1")).toBeVisible();
  await expect(page.locator(".import-preview-list article")).toHaveCount(50);
  await expect(page.getByText("Sayfa 1 / 3 (120 satır)")).toBeVisible();
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(320);

  await page.getByRole("button",{name:"Sonraki sayfa →"}).click();
  await expect(page.getByText("Sayfa 2 / 3 (120 satır)")).toBeVisible();
  await expect(page.getByText("Satır 52 · SKU-0051")).toBeVisible();

  await page.getByLabel("Önizleme durumu").selectOption("errors");
  await expect(page.locator(".import-preview-list article")).toHaveCount(1);
  await expect(page.getByText("Satır 67 · SKU-0066")).toBeVisible();

  await page.getByLabel("Önizleme durumu").selectOption("all");
  await page.getByLabel("Önizlemede ara").fill("cizgili urun 120");
  await expect(page.locator(".import-preview-list article")).toHaveCount(1);
  await expect(page.getByText("Satır 121 · SKU-0120")).toBeVisible();
});

