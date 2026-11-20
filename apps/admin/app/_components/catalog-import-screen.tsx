"use client";
import { useState } from "react";
import Link from "next/link";
import { adminRequest } from "../../lib/admin-client";
import {
  downloadImportTemplate,
  filterImportLines,
  paginateImportLines,
  readImportFile,
  summarizeImportLines,
  type ImportPreview,
  type ImportPreviewFilterMode,
} from "../../lib/catalog-import";

const labels: Record<string,string>={barcode:"Barkod",publicPrice:"Fiyat",stockQuantity:"Stok",vatRate:"KDV",name:"Ürün adı",slug:"Ürün adresi",categorySlug:"Kategori kodu",brandName:"Marka",description:"Açıklama",saleUnit:"Satış birimi",packageQuantity:"Paket adedi"};
export function CatalogImportScreen() {
  const [file,setFile]=useState<File|null>(null),[preview,setPreview]=useState<ImportPreview|null>(null);
  const [busy,setBusy]=useState(false),[error,setError]=useState(""),[confirmed,setConfirmed]=useState(false);
  const [filterMode,setFilterMode]=useState<ImportPreviewFilterMode>("all"),[searchQuery,setSearchQuery]=useState(""),[page,setPage]=useState(0);
  async function inspect(){if(!file)return;setBusy(true);setError("");setPreview(null);setConfirmed(false);setFilterMode("all");setSearchQuery("");setPage(0);
    try{setPreview(await adminRequest<ImportPreview>("catalog/imports/preview","POST",await readImportFile(file)));}
    catch(e){setError(e instanceof Error?e.message:"Dosya okunamadı.");}finally{setBusy(false);}}
  async function apply(){if(!preview||!confirmed)return;setBusy(true);setError("");
    try{setPreview(await adminRequest<ImportPreview>(`catalog/imports/${preview.id}/apply`,"POST"));setConfirmed(false);}
    catch(e){setError(e instanceof Error?e.message:"Aktarım uygulanamadı.");}finally{setBusy(false);}}
  async function template(){setBusy(true);setError("");try{await downloadImportTemplate();}catch{setError("Şablon hazırlanamadı.");}finally{setBusy(false);}}
  const summary = preview ? summarizeImportLines(preview.lines) : null;
  const filteredLines = preview ? filterImportLines(preview.lines, filterMode, searchQuery) : [];
  const paginated = paginateImportLines(filteredLines, page);
  return <div className="catalog-import-screen"><Link href="/urunler">← Ürünlere dön</Link>
    <section className="admin-section"><h1>Toplu ürün aktarımı</h1>
      <p>Önce dosyayı kontrol edin, değişiklikleri inceleyin ve sonra onaylayın. En fazla 1000 satır ve 2 MB. Önizleme 30 dakika geçerlidir.</p>
      <p>Yeni SKU: ad, ürün adresi, kategori kodu ve marka zorunludur; ürün taslak açılır. Mevcut SKU: yalnız barkod, fiyat, stok ve KDV güncellenir. Kategori, marka ve açıklamayı boş bırakın. Netsis kayıtları değiştirilemez.</p>
      <details><summary>Şablon sütunları</summary><ul><li>skuCode / barcode: SKU ve barkod; Excel’de metin hücresi kullanın.</li><li>publicPrice / stockQuantity / vatRate: fiyat, stok, KDV; binlik ayırıcı kullanmayın.</li><li>name / slug: ürün adı ve küçük harfli ürün adresi.</li><li>categorySlug / brandName / description: kategori kodu, marka ve açıklama.</li><li>saleUnit / packageQuantity (isteğe bağlı): satış birimi (ADET, KUTU, PAKET, KOLI, GRAM, KG, LITRE, METRE) ve paket adedi. Boş bırakılırsa mevcut SKU’da değer korunur, yeni SKU’da ADET ve 1 olur. Yalnız KUTU, PAKET ve KOLI için adet 1’den büyük olabilir; pakete geçerken adedi de yazın. Aynı barkod iki farklı paket içeriğini temsil edemez.</li></ul></details>
      <div className="import-actions"><button className="table-action" disabled={busy} onClick={()=>void template()}>Excel şablonunu indir</button>
        <label>Ürün dosyası<input type="file" accept=".csv,.xlsx" disabled={busy} onChange={e=>{setFile(e.target.files?.[0]??null);setPreview(null);setError("");setConfirmed(false);setFilterMode("all");setSearchQuery("");setPage(0);}} /></label>
        <button className="primary-action" disabled={busy||!file} onClick={()=>void inspect()}>{busy?"İşleniyor…":"Dosyayı kontrol et"}</button></div>
      {error&&<p role="alert" className="admin-alert">{error}</p>}
      {preview?.status==="APPLIED"&&<p role="status" className="admin-alert">Aktarım tamamlandı. {preview.lines.length} satır uygulandı. Yeni ürünler taslak durumunda.</p>}
    </section>
    {preview&&summary&&<section className="admin-section" aria-label="Aktarım önizlemesi"><h2>{preview.lines.length} satırın önizlemesi</h2>
      <p className="admin-note">Yeni taslak ürün: {summary.createCount} · Mevcut SKU güncellemesi: {summary.updateCount} · Hatalı satır: {summary.errorCount}</p>
      {!preview.valid&&<p role="alert">Hatalı satırları dosyada düzeltip tekrar kontrol edin. Henüz hiçbir ürün değiştirilmedi.</p>}
      {preview.lines.length>1&&<div className="ops-filters">
        <label>Önizleme durumu
          <select aria-label="Önizleme durumu" value={filterMode} onChange={e=>{setFilterMode(e.target.value as ImportPreviewFilterMode);setPage(0);}}>
            <option value="all">Tüm satırlar ({summary.total})</option>
            <option value="errors">Hatalı satırlar ({summary.errorCount})</option>
            <option value="create">Yeni taslak ürünler ({summary.createCount})</option>
            <option value="update">Mevcut SKU güncellemeleri ({summary.updateCount})</option>
          </select>
        </label>
        <label>Önizlemede ara
          <input type="search" value={searchQuery} onChange={e=>{setSearchQuery(e.target.value);setPage(0);}} placeholder="SKU, barkod, ürün adı veya satır no" autoComplete="off" />
        </label>
      </div>}
      {paginated.items.length===0&&<p className="admin-note">Seçilen filtreye uygun önizleme satırı bulunamadı.</p>}
      <div className="import-preview-list">{paginated.items.map(line=><article key={line.row}><h3>Satır {line.row} · {line.input?.skuCode||"SKU eksik"}</h3><p>{line.action==="CREATE"?"Yeni taslak ürün":"Mevcut SKU güncellemesi"}</p>
        {line.action==="CREATE"&&<dl>{Object.entries(line.input??{}).filter(([key])=>["name","slug","categorySlug","brandName","description"].includes(key)).map(([key,value])=><div key={key}><dt>{labels[key]??key}</dt><dd>{value||"—"}</dd></div>)}</dl>}
        <dl>{Object.entries(line.after).map(([key,value])=><div key={key}><dt>{labels[key]??key}</dt><dd>{line.action==="UPDATE"?`${line.before[key]||"Boş"} → `:""}{value||"Boş"}</dd></div>)}</dl>
        {line.errors.length>0&&<ul className="import-errors">{line.errors.map(message=><li key={message}>{message}</li>)}</ul>}
      </article>)}</div>
      {paginated.totalPages>1&&<nav className="ops-pagination" aria-label="Önizleme sayfaları">
        <button type="button" disabled={paginated.page<=0} onClick={()=>setPage(p=>Math.max(0,p-1))}>← Önceki sayfa</button>
        <span>Sayfa {paginated.page+1} / {paginated.totalPages} ({paginated.totalItems} satır)</span>
        <button type="button" disabled={paginated.page+1>=paginated.totalPages} onClick={()=>setPage(p=>Math.min(paginated.totalPages-1,p+1))}>Sonraki sayfa →</button>
      </nav>}
      {preview.status!=="APPLIED"&&<><label className="check-row"><input type="checkbox" checked={confirmed} disabled={!preview.valid||busy} onChange={e=>setConfirmed(e.target.checked)} /> Önizlemedeki değişiklikleri kontrol ettim ve onaylıyorum.</label>
        <button className="primary-action" disabled={!preview.valid||!confirmed||busy} onClick={()=>void apply()}>Onaylanan aktarımı uygula</button></>}
    </section>}
  </div>;
}
