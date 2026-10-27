import {expect,test,type Page} from "@playwright/test";
import { watchCsp, type CspGuard } from "./csp-guard";

// Every test of this file also fails on a Content-Security-Policy violation.
let cspGuard: CspGuard;
test.beforeEach(async ({ page }) => { cspGuard = await watchCsp(page); });
test.afterEach(() => { expect(cspGuard.violations()).toEqual([]); });
const image={assetId:null,alt:"",x:50,y:50};
const initialDocument={hero:{title:"Günlük hayatına küçük bir yenilik.",text:"Mağazamız",label:"Keşfet",href:"/arama",image},categories:[],sections:["hero","categories","featured","stories","daily"],stories:[]};
const png=Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAFAAAAA8CAIAAAB+RarbAAAAY0lEQVR4nO3PAQ3AIADAMEAmchCGtrv4k71VsM197viT9XXA2wzXGa4zXGe4znCd4TrDdYbrDNcZrjNcZ7jOcJ3hOsN1husM1xmuM1xnuM5wneE6w3WG6wzXGa4zXGe4znDdA+6VAhLOxmiUAAAAAElFTkSuQmCC","base64");
async function mock(page:Page){
 const state={version:0,draft:structuredClone(initialDocument),published:null as unknown,publishedAt:null as string|null};const requests={publish:0,uploads:0,conflict:false,unavailable:false};
 const linkError="Bağlantı hedefi mağazada erişilebilir değil: /urun/missing. Yayındaki bir ürün, kategori veya koleksiyon seçin.";
 let media=[{id:1,productId:1,kind:"IMAGE",sortOrder:0,altText:"Birinci"},{id:2,productId:1,kind:"IMAGE",sortOrder:1,altText:"İkinci"}];
 await page.route("**/api/csrf",r=>r.fulfill({json:{token:"test-only"}}));
 await page.route("**/api/media/*",r=>r.fulfill({body:png,contentType:"image/png"}));
 await page.route("**/api/admin/**",async r=>{const req=r.request(),url=new URL(req.url()),key=url.pathname.slice(11);
  if(key==="auth/me")return r.fulfill({json:{id:1,email:"editor@example.test",roles:["ADMIN"]}});
  if(key==="catalog/categories")return r.fulfill({json:[{id:1,slug:"kirtasiye",name:"Kırtasiye"},{id:2,slug:"ev-yasam",name:"Ev ve Yaşam"}]});
  if(key==="editorial"){
   if(req.method()==="PUT"){if(requests.conflict)return r.fulfill({status:409,json:{error:"Vitrin başka bir personel tarafından değiştirildi."}});if(req.postDataJSON().draft.hero.href==="/urun/missing")return r.fulfill({status:400,json:{error:linkError}});state.draft=req.postDataJSON().draft;state.version++;}
   return r.fulfill({json:state});
  }
  if(key==="editorial/publish"){if(requests.unavailable)return r.fulfill({status:400,json:{error:linkError}});requests.publish++;state.published=structuredClone(state.draft);state.version++;state.publishedAt="2026-09-29T18:00:00Z";return r.fulfill({json:state});}
  if(key==="editorial/assets")return r.fulfill({json:{id:29,width:400,height:300,byteSize:1000}});
  if(key.startsWith("editorial/assets/"))return r.fulfill({body:png,contentType:"image/png"});
  if(key==="catalog/media-match")return r.fulfill({json:url.searchParams.get("code")==="00129"?[{productId:1,name:"Defter",skuCode:"00129",barcode:"000129"}]:[]});
  if(key==="catalog/products/1/media")return r.fulfill({json:media});
  if(key==="catalog/products/1/media/append"){requests.uploads++;return r.fulfill({json:{id:3}});}
  if(key==="catalog/products/1/media/order"){const ids=req.postDataJSON().orderedIds as number[];media=ids.map((id,i)=>({...media.find(m=>m.id===id)!,sortOrder:i}));return r.fulfill({json:media});}
  return r.fulfill({status:404});
 });return requests;
}
for(const width of [320,1440]){
 test(`editorial link error preserves edits and can be corrected at ${width}px`,async({page})=>{
  const requests=await mock(page);await page.setViewportSize({width,height:950});await page.goto("/vitrin");
  const save=page.getByRole("button",{name:"Taslağı kaydet",exact:true});
  const publish=page.getByRole("button",{name:"Kaydedilmiş taslağı mağazaya uygula"});
  await page.getByLabel("Başlık",{exact:true}).fill("Kaybolmayan başlık");
  await page.getByLabel("Buton bağlantısı",{exact:true}).fill("/urun/missing");
  await save.click();
  await expect(page.getByRole("status")).toContainText("Bağlantı hedefi mağazada erişilebilir değil");
  await expect(page.getByLabel("Başlık",{exact:true})).toHaveValue("Kaybolmayan başlık");
  await expect(page.getByLabel("Buton bağlantısı",{exact:true})).toHaveValue("/urun/missing");
  await expect(save).toBeEnabled();await expect(publish).toBeDisabled();
  expect(requests.publish).toBe(0);
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  await page.screenshot({path:`test-results/editorial-link-error-${width}.png`,fullPage:true});
  await page.getByLabel("Buton bağlantısı",{exact:true}).fill("/firsatlar");
  await save.click();await expect(publish).toBeEnabled();
  requests.unavailable=true;await publish.click();
  await expect(page.getByRole("status")).toContainText("Bağlantı hedefi mağazada erişilebilir değil");
  await expect(page.getByLabel("Başlık",{exact:true})).toHaveValue("Kaybolmayan başlık");
  expect(requests.publish).toBe(0);
  requests.unavailable=false;await publish.click();
  await expect(page.getByText("Kaydedilmiş taslak mağaza içeriğine uygulandı.")).toBeVisible();
  expect(requests.publish).toBe(1);
 });
 test(`editorial draft preview publish and conflict at ${width}px`,async({page})=>{
  const requests=await mock(page);await page.setViewportSize({width,height:950});await page.goto("/vitrin");
  await page.getByLabel("Başlık",{exact:true}).fill("Evin için yeni fikirler");
  await expect(page.getByRole("button",{name:"Kaydedilmiş taslağı mağazaya uygula"})).toBeDisabled();
  await expect(page.locator(".editorial-preview h2")).toHaveText("Evin için yeni fikirler");
  await page.getByLabel("Kategori seç",{exact:true}).selectOption("kirtasiye");
  await page.getByLabel("Kırtasiye fotoğrafı",{exact:true}).setInputFiles({name:"kirtasiye.png",mimeType:"image/png",buffer:png});
  await expect(page.getByText("Fotoğraf hazır. Taslağı kaydetmeyi unutmayın.")).toBeVisible();
  await page.getByRole("button",{name:"Kategoriler yukarı",exact:true}).click();
  await page.getByRole("button",{name:"Taslağı kaydet",exact:true}).click();
  await expect(page.getByText("Taslak kaydedildi. Mağazadaki içerik henüz değişmedi.")).toBeVisible();expect(requests.publish).toBe(0);
  await page.getByRole("button",{name:"Kaydedilmiş taslağı mağazaya uygula"}).click();
  await expect.poll(()=>requests.publish).toBe(1);
  await page.getByRole("button",{name:"Masaüstü önizleme"}).click();
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  await page.screenshot({path:`test-results/editorial-${width}.png`,fullPage:true});
  await page.getByLabel("Başlık",{exact:true}).fill("Kaybolmasın");requests.conflict=true;
  await page.getByRole("button",{name:"Taslağı kaydet",exact:true}).click();
  await expect(page.getByText("Vitrin başka bir personel tarafından değiştirildi.")).toBeVisible();
  await expect(page.getByLabel("Başlık",{exact:true})).toHaveValue("Kaybolmasın");
 });
 test(`photo match upload retry guard and cover order at ${width}px`,async({page})=>{
  const requests=await mock(page);await page.setViewportSize({width,height:950});await page.goto("/fotograflar");
  await page.getByLabel("Fotoğraf dosyaları").setInputFiles([{name:"00129__1.png",mimeType:"image/png",buffer:png},{name:"unknown.png",mimeType:"image/png",buffer:png}]);
  await expect(page.getByLabel("1. dosya kodu")).toHaveValue("00129");
  await page.getByRole("button",{name:"Kodları eşleştir"}).click();
  await expect(page.getByText("Eşleşme bulunamadı",{exact:true})).toBeVisible();
  await page.getByRole("button",{name:"Eşleşen fotoğrafları yükle"}).click();
  await expect(page.getByText("Yüklendi",{exact:true})).toBeVisible();expect(requests.uploads).toBe(1);
  await expect(page.getByRole("button",{name:"Eşleşen fotoğrafları yükle"})).toBeDisabled();
  await page.getByRole("button",{name:"Ürün fotoğraflarını aç"}).click();
  await expect(page.locator(".photo-gallery img")).toHaveCount(2);
  await page.locator(".photo-gallery article").nth(1).getByRole("button",{name:"Kapak yap"}).click();
  await expect(page.locator(".photo-gallery img").first()).toHaveAttribute("src","/api/media/2");
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(width);
  await page.screenshot({path:`test-results/photos-${width}.png`,fullPage:true});
 });
}
