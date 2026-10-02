"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { adminGet, adminRequest, adminUpload, type AdminMedia } from "../../lib/admin-client";

type Match={productId:number;name:string;skuCode:string;barcode:string|null};
type Row={key:string;file:File;code:string;matches:Match[];productId:number|null;status:"pending"|"matched"|"done"|"error";note:string};
function LocalPhoto({file}:{file:File}) {
  const [src,setSrc]=useState<string|null>(null);
  useEffect(()=>{if(file.size>10*1024*1024 || !["image/jpeg","image/png"].includes(file.type))return;const url=URL.createObjectURL(file);setSrc(url);return()=>URL.revokeObjectURL(url);},[file]);
  return src?<img className="photo-local-preview" src={src} alt={`${file.name} önizlemesi`} />:null;
}
export function PhotoScreen(){
  const [rows,setRows]=useState<Row[]>([]);const [type,setType]=useState("SKU");const [busy,setBusy]=useState(false);const [message,setMessage]=useState("");
  const [code,setCode]=useState("");const [matches,setMatches]=useState<Match[]>([]);const [product,setProduct]=useState<Match|null>(null);const [media,setMedia]=useState<AdminMedia[]>([]);
  const update=(key:string,patch:Partial<Row>)=>setRows(current=>current.map(row=>row.key===key?{...row,...patch}:row));
  function select(files:FileList|null){if(!files)return;const list=Array.from(files);if(rows.length+list.length>20){setMessage("Bir seferde en fazla 20 dosya seçin.");return;}
    setRows(current=>[...current,...list.map(file=>({key:crypto.randomUUID(),file,code:file.name.replace(/\.[^.]+$/,"").replace(/__[1-3]$/,""),matches:[],productId:null,status:"pending" as const,note:"Eşleştirme bekliyor"}))]);setMessage("");}
  async function matchRows(){setBusy(true);setMessage("");try{for(const row of rows.filter(r=>r.status!=="done")){
    if(row.file.size>10*1024*1024 || !["image/jpeg","image/png"].includes(row.file.type)){update(row.key,{status:"error",productId:null,note:"JPEG / PNG, en fazla 10 MB olmalı."});continue;}
    try{const result=await adminGet<Match[]>(`catalog/media-match?type=${type}&code=${encodeURIComponent(row.code)}`);const unique=Array.from(new Map(result.map(m=>[m.productId,m])).values());update(row.key,{matches:unique,productId:unique.length===1?unique[0].productId:null,status:unique.length===1?"matched":"pending",note:unique.length===0?"Eşleşme bulunamadı":unique.length===1?"Yüklemeye hazır":"Birden fazla ürün: ürünü seçin"});}catch(e){update(row.key,{status:"error",productId:null,note:e instanceof Error?e.message:"Eşleştirilemedi"});}
  }}finally{setBusy(false);}}
  async function upload(){setBusy(true);setMessage("");let done=0;try{for(const row of rows.filter(r=>r.productId!==null&&r.status!=="done")){
    try{await adminUpload(`catalog/products/${row.productId}/media/append`,row.file,{uploadKey:row.key,altText:row.matches.find(m=>m.productId===row.productId)?.name??row.code});update(row.key,{status:"done",note:"Yüklendi"});done++;}catch(e){update(row.key,{status:"error",note:e instanceof Error?e.message:"Yüklenemedi"});}
  }setMessage(`${done} fotoğraf yüklendi. Başarılı satırlar tekrar gönderilmez; hatalı satırları kontrol edip yeniden deneyebilirsiniz.`);if(product)setMedia(await adminGet<AdminMedia[]>(`catalog/products/${product.productId}/media`));}catch(e){setMessage(e instanceof Error?e.message:"Liste yenilenemedi.");}finally{setBusy(false);}}
  async function lookup(){setBusy(true);setMessage("");setMatches([]);setProduct(null);setMedia([]);try{const result=await adminGet<Match[]>(`catalog/media-match?type=${type}&code=${encodeURIComponent(code)}`);setMatches(Array.from(new Map(result.map(m=>[m.productId,m])).values()));if(!result.length)setMessage("Bu kodla ürün bulunamadı.");}catch(e){setMessage(e instanceof Error?e.message:"Arama başarısız.");}finally{setBusy(false);}}
  async function inspect(match:Match){setBusy(true);setMessage("");setProduct(null);setMedia([]);try{setMedia(await adminGet<AdminMedia[]>(`catalog/products/${match.productId}/media`));setProduct(match);}catch(e){setMessage(e instanceof Error?e.message:"Fotoğraflar yüklenemedi.");}finally{setBusy(false);}}
  async function order(ids:number[]){if(!product)return;setBusy(true);setMessage("");try{setMedia(await adminRequest<AdminMedia[]>(`catalog/products/${product.productId}/media/order`,"PUT",{expectedIds:media.filter(m=>m.kind==="IMAGE").map(m=>m.id),orderedIds:ids}));setMessage("Kapak fotoğrafı ve sıralama kaydedildi.");}catch(e){setMessage(e instanceof Error?e.message:"Sıralama kaydedilemedi.");}finally{setBusy(false);}}
  const images=media.filter(m=>m.kind==="IMAGE");
  return <>
    <div className="admin-page-heading"><h1>Fotoğraflar</h1><p>Ürünlerin gerçek fotoğraflarını yükle, kapaklarını seç ve sırala.</p></div>
    {message&&<p className="admin-alert" role="status">{message}</p>}
    <section className="admin-section"><h2>Toplu fotoğraf yükleme</h2><p>Dosya adını SKU veya barkodla aynı yap. Aynı ürün için <code>SKU__1.jpg</code>, <code>SKU__2.jpg</code> kullanabilirsin. Önce eşleşmeleri kontrol et, sonra yükle.</p>
      <fieldset disabled={busy} className="editorial-fields"><label>Eşleştirme türü<select value={type} onChange={e=>{setType(e.target.value);setRows(current=>current.map(r=>r.status==="done"?r:{...r,matches:[],productId:null,status:"pending",note:"Yeniden eşleştirin"}));setMatches([]);}}><option value="SKU">SKU</option><option value="BARCODE">Barkod</option></select></label>
      <label>Fotoğraf dosyaları<input type="file" multiple accept="image/jpeg,image/png" onChange={e=>{select(e.target.files);e.target.value="";}} /></label>
      <small>20 dosya / işlem · dosya başına 10 MB · ürün başına 3 fotoğraf. Dolu alanların üzerine yazılmaz.</small>
      <div className="editorial-actions"><button disabled={!rows.some(r=>r.status!=="done")} onClick={()=>void matchRows()}>Kodları eşleştir</button><button disabled={!rows.some(r=>r.productId!==null&&r.status!=="done")} onClick={()=>void upload()}>Eşleşen fotoğrafları yükle</button><button disabled={!rows.length} onClick={()=>setRows([])}>Listeyi temizle</button></div>
      <div className="photo-queue">{rows.map((r,i)=><article className="photo-queue-row" key={r.key}><LocalPhoto file={r.file} /><strong>{r.file.name}</strong><label>{i+1}. dosya kodu<input value={r.code} disabled={r.status==="done"} onChange={e=>update(r.key,{code:e.target.value,matches:[],productId:null,status:"pending",note:"Yeniden eşleştirin"})} /></label>
        {r.matches.length>1?<label>Hedef ürün<select value={r.productId??""} disabled={r.status==="done"} onChange={e=>update(r.key,{productId:e.target.value?Number(e.target.value):null,status:e.target.value?"matched":"pending",note:e.target.value?"Yüklemeye hazır":"Ürün seçin"})}><option value="">Ürün seçin</option>{r.matches.map(m=><option key={m.productId} value={m.productId}>{m.name} · {m.skuCode}</option>)}</select></label>:r.matches[0]&&<span>{r.matches[0].name} · {r.matches[0].skuCode}</span>}
        <span role="status">{r.note}</span>{r.productId&&<button onClick={()=>void inspect(r.matches.find(m=>m.productId===r.productId)!)}>Ürün fotoğraflarını aç</button>}
        {r.status!=="done"&&<button onClick={()=>setRows(current=>current.filter(x=>x.key!==r.key))}>Satırı kaldır</button>}
      </article>)}</div></fieldset>
    </section>
    <section className="admin-section"><h2>Kapak ve sıralama</h2><p>Bir ürünü koduyla bul. İlk fotoğraf kapaktır; fotoğrafları yeniden yüklemeden sıralayabilirsin.</p>
      <form className="editorial-actions" onSubmit={e=>{e.preventDefault();void lookup();}}><label>Ürün kodu<input value={code} onChange={e=>setCode(e.target.value)} required /></label><button disabled={busy}>Fotoğrafları bul</button></form>
      {matches.map(m=><button className="photo-match" disabled={busy} key={m.productId} onClick={()=>void inspect(m)}>{m.name} · {m.skuCode}</button>)}
      {product&&<><h3>{product.name}</h3><button disabled={busy} onClick={()=>void inspect(product)}>Fotoğraf listesini yenile</button>{!images.length&&<p>Panelden yüklenen fotoğraf yok.</p>}
      <div className="photo-gallery">{images.map((m,i)=><article key={m.id}><img src={`/api/media/${m.id}`} alt={m.altText??product.name} /><strong>{i===0?"Kapak fotoğrafı":`Fotoğraf ${i+1}`}</strong><div className="editorial-actions"><button disabled={busy||i===0} onClick={()=>void order([m.id,...images.filter(x=>x.id!==m.id).map(x=>x.id)])}>Kapak yap</button><button disabled={busy||i===0} aria-label={`Fotoğraf ${i+1} sola`} onClick={()=>{const ids=images.map(x=>x.id);[ids[i-1],ids[i]]=[ids[i],ids[i-1]];void order(ids);}}>←</button><button disabled={busy||i===images.length-1} aria-label={`Fotoğraf ${i+1} sağa`} onClick={()=>{const ids=images.map(x=>x.id);[ids[i+1],ids[i]]=[ids[i],ids[i+1]];void order(ids);}}>→</button></div></article>)}</div></>}
      <p>Tekli değiştirme, silme ve fotoğrafı eksik ürün filtresi için <Link href="/urunler">Ürünler sayfasını aç</Link>.</p>
    </section>
  </>;
}
