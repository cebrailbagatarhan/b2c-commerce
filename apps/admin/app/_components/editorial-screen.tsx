"use client";
import { brand } from "@29harf/ui/brand";
import { useEffect, useState } from "react";
import { adminGet, adminRequest, adminUpload, type AdminCategory } from "../../lib/admin-client";
import { blankImage, sectionLabels, type EditorialDocument, type EditorialImage, type EditorialState } from "../../lib/editorial";

function Picture({ value }: { value: EditorialImage }) {
  return value.assetId ? <img src={`/api/admin/editorial/assets/${value.assetId}`} alt={value.alt} style={{ objectPosition: `${value.x}% ${value.y}%` }} /> : <span className="editorial-placeholder">Mevcut kategori görseli</span>;
}
function ImageEditor({ label, value, onChange, busy, upload }: { label: string; value: EditorialImage; onChange: (value: EditorialImage)=>void; busy: boolean; upload: (file:File)=>void }) {
  return <div className="editorial-image-editor">
    <div className="editorial-image-preview"><Picture value={value} /></div>
    <label>{label} fotoğrafı<input type="file" accept="image/jpeg,image/png" disabled={busy} onChange={event=>{const file=event.target.files?.[0]; event.target.value=""; if(file) upload(file);}} /></label>
    <small>JPEG / PNG · en fazla 10 MB. Yükleme sonrası taslağı kaydedin.</small>
    <label>Görsel açıklaması<input maxLength={300} value={value.alt} onChange={e=>onChange({...value,alt:e.target.value})} /></label>
    <label>Yatay odak · {value.x}%<input type="range" min="0" max="100" value={value.x} onChange={e=>onChange({...value,x:Number(e.target.value)})} /></label>
    <label>Dikey odak · {value.y}%<input type="range" min="0" max="100" value={value.y} onChange={e=>onChange({...value,y:Number(e.target.value)})} /></label>
    {value.assetId && <button type="button" className="table-action" onClick={()=>onChange(blankImage())}>Özel görseli kaldır</button>}
  </div>;
}
export function EditorialScreen() {
  const [state,setState]=useState<EditorialState|null>(null);
  const [draft,setDraft]=useState<EditorialDocument|null>(null);
  const [categories,setCategories]=useState<AdminCategory[]>([]);
  const [message,setMessage]=useState(""); const [busy,setBusy]=useState(false);
  const [loading,setLoading]=useState(true); const [reload,setReload]=useState(0);
  const [mobile,setMobile]=useState(true); const [selected,setSelected]=useState("");
  const dirty=!!draft && JSON.stringify(draft)!==JSON.stringify(state?.draft);
  useEffect(()=>{const controller=new AbortController(); setLoading(true); setMessage("");
    void Promise.all([adminGet<EditorialState>("editorial",controller.signal),adminGet<AdminCategory[]>("catalog/categories",controller.signal)])
      .then(([s,c])=>{if(!controller.signal.aborted){setState(s);setDraft(s.draft);setCategories(c);}})
      .catch(e=>{if(!controller.signal.aborted)setMessage(e.message);}).finally(()=>{if(!controller.signal.aborted)setLoading(false);});
    return ()=>controller.abort();
  },[reload]);
  useEffect(()=>{if(!dirty)return;const warn=(e:BeforeUnloadEvent)=>e.preventDefault();window.addEventListener("beforeunload",warn);return()=>window.removeEventListener("beforeunload",warn);},[dirty]);
  async function save(publish=false) {
    if(!state || !draft)return;setBusy(true);setMessage("");
    try {const s=await adminRequest<EditorialState>(publish?"editorial/publish":"editorial",publish?"POST":"PUT",publish?{version:state.version}:{version:state.version,draft});setState(s);setDraft(s.draft);setMessage(publish?"Kaydedilmiş taslak mağaza içeriğine uygulandı.":"Taslak kaydedildi. Mağazadaki içerik henüz değişmedi.");}
    catch(e){setMessage(e instanceof Error?e.message:"Kaydedilemedi.");}finally{setBusy(false);}
  }
  async function upload(file:File,apply:(image:EditorialImage)=>void,label:string) {
    if(file.size>10*1024*1024){setMessage("Fotoğraf en fazla 10 MB olabilir.");return;}
    setBusy(true);setMessage("");try {const asset=await adminUpload<{id:number}>("editorial/assets",file,{});apply({...blankImage(),assetId:asset.id,alt:label});setMessage("Fotoğraf hazır. Taslağı kaydetmeyi unutmayın.");}
    catch(e){setMessage(e instanceof Error?e.message:"Fotoğraf yüklenemedi.");}finally{setBusy(false);}
  }
  if(loading)return <p role="status">Vitrin yükleniyor…</p>;
  if(!state||!draft)return <section className="admin-section"><p role="alert">{message}</p><button onClick={()=>setReload(n=>n+1)}>Tekrar dene</button></section>;
  const change=(patch:Partial<EditorialDocument>)=>setDraft({...draft,...patch});
  const setHeroImage=(image:EditorialImage)=>change({hero:{...draft.hero,image}});
  const categoryIndex=draft.categories.findIndex(c=>c.slug===selected);
  const categoryImage=categoryIndex<0?blankImage():draft.categories[categoryIndex].image;
  const categoryName=categories.find(c=>c.slug===selected)?.name??selected;
  const setCategoryImage=(image:EditorialImage)=>change({categories:categoryIndex<0?[...draft.categories,{slug:selected,image}]:draft.categories.map(c=>c.slug===selected?{...c,image}:c)});
  const move=(list:string[],index:number,delta:number)=>{const result=[...list];[result[index],result[index+delta]]=[result[index+delta],result[index]];return result;};
  const previewCategories=[...categories].sort((a,b)=>{const rank=(s:string)=>{const i=draft.categories.findIndex(c=>c.slug===s);return i<0?1000:i;};return rank(a.slug)-rank(b.slug);});
  return <>
    <div className="admin-page-heading"><h1>Vitrin</h1><p>Kendi fotoğraflarınla mağazanı düzenle. Önce taslağı kaydet, önizlemeyi incele ve hazır olduğunda mağazaya uygula.</p></div>
    {message&&<p className="admin-alert" role="status">{message}</p>}
    <div className="editorial-actions"><span>{dirty?"Kaydedilmemiş değişiklikler var":"Taslak güncel"} · {state.publishedAt?`Son yayın: ${new Date(state.publishedAt).toLocaleString("tr-TR",{timeZone:"Europe/Istanbul"})}`:"Henüz özel vitrin yayınlanmadı"}</span>
      <button disabled={busy||!dirty} onClick={()=>void save()}>Taslağı kaydet</button>
      <button disabled={busy||dirty} onClick={()=>void save(true)}>Kaydedilmiş taslağı mağazaya uygula</button>
    </div>
    <fieldset disabled={busy} className="editorial-fields">
      <section className="admin-section"><h2>Karşılama alanı</h2><div className="editorial-form-grid"><div>
        <label>Başlık<input maxLength={100} value={draft.hero.title} onChange={e=>change({hero:{...draft.hero,title:e.target.value}})} /></label>
        <label>Açıklama<textarea maxLength={300} value={draft.hero.text} onChange={e=>change({hero:{...draft.hero,text:e.target.value}})} /></label>
        <label>Buton metni<input maxLength={60} value={draft.hero.label} onChange={e=>change({hero:{...draft.hero,label:e.target.value}})} /></label>
        <label>Buton bağlantısı<input value={draft.hero.href} onChange={e=>change({hero:{...draft.hero,href:e.target.value}})} placeholder="/kategori/ev-yasam" /></label>
        <small>Örnek: /arama, /kategori/ev-yasam, /urun/urun-adi, /firsatlar. Ürün, kategori ve koleksiyon bağlantıları kaydederken ve mağazaya uygularken kontrol edilir; hedef mağazada erişilebilir olmalı.</small>
      </div><ImageEditor label="Karşılama" value={draft.hero.image} onChange={setHeroImage} busy={busy} upload={file=>void upload(file,setHeroImage,"Karşılama görseli")} /></div></section>
      <section className="admin-section"><h2>Kategori fotoğrafları</h2><p>Kategori seçip kendi fotoğrafını ekle. Odak noktası dar mobil kartlarda da kullanılır.</p>
        <label>Kategori seç<select aria-label="Kategori seç" value={selected} onChange={e=>setSelected(e.target.value)}><option value="">Kategori seçin</option>{categories.map(c=><option key={c.slug} value={c.slug}>{c.name}</option>)}</select></label>
        {selected&&categoryIndex<0&&<button onClick={()=>setCategoryImage(blankImage())}>Kategoriyi öne al</button>}
        {selected&&<ImageEditor label={categoryName} value={categoryImage} onChange={setCategoryImage} busy={busy} upload={file=>void upload(file,setCategoryImage,categoryName)} />}
        <h3>Öne alınan kategoriler</h3><p>Buradaki kategoriler listede önce görünür. Diğer kategoriler mevcut sırayla devam eder.</p>
        {draft.categories.map((c,i)=><div className="editorial-sort-row" key={c.slug}><span>{categories.find(x=>x.slug===c.slug)?.name??c.slug}</span><button disabled={i===0} onClick={()=>change({categories:move(draft.categories.map(x=>x.slug),i,-1).map(slug=>draft.categories.find(x=>x.slug===slug)!)})} aria-label={`${c.slug} yukarı`}>↑</button><button disabled={i===draft.categories.length-1} onClick={()=>change({categories:move(draft.categories.map(x=>x.slug),i,1).map(slug=>draft.categories.find(x=>x.slug===slug)!)})} aria-label={`${c.slug} aşağı`}>↓</button></div>)}
      </section>
      <section className="admin-section"><h2>Ana sayfa sırası</h2>{draft.sections.map((key,i)=><div className="editorial-sort-row" key={key}><span>{sectionLabels[key]}</span><button disabled={i===0} aria-label={`${sectionLabels[key]} yukarı`} onClick={()=>change({sections:move(draft.sections,i,-1)})}>↑</button><button disabled={i===4} aria-label={`${sectionLabels[key]} aşağı`} onClick={()=>change({sections:move(draft.sections,i,1)})}>↓</button></div>)}</section>
      <section className="admin-section"><h2>Tanıtım kartları</h2><p>En fazla dört fotoğraflı kart ekleyebilirsin. Kart yoksa mevcut kategori tanıtımları kullanılır.</p>
        {draft.stories.map((s,i)=><fieldset className="editorial-story-form" key={i}><legend>Kart {i+1}</legend><label>Kart başlığı<input maxLength={100} value={s.title} onChange={e=>change({stories:draft.stories.map((x,n)=>n===i?{...x,title:e.target.value}:x)})} /></label><label>Kart açıklaması<input maxLength={240} value={s.text} onChange={e=>change({stories:draft.stories.map((x,n)=>n===i?{...x,text:e.target.value}:x)})} /></label><label>Kart bağlantısı<input value={s.href} onChange={e=>change({stories:draft.stories.map((x,n)=>n===i?{...x,href:e.target.value}:x)})} /></label>
          <ImageEditor label={`Kart ${i+1}`} value={s.image} busy={busy} onChange={image=>change({stories:draft.stories.map((x,n)=>n===i?{...x,image}:x)})} upload={file=>void upload(file,image=>change({stories:draft.stories.map((x,n)=>n===i?{...x,image}:x)}),s.title||"Tanıtım görseli")} />
          <button type="button" onClick={()=>change({stories:draft.stories.filter((_,n)=>n!==i)})}>Kartı kaldır</button>
        </fieldset>)}
        <button disabled={draft.stories.length>=4} onClick={()=>change({stories:[...draft.stories,{title:"",text:"",href:"/arama",image:blankImage()}]})}>Tanıtım kartı ekle</button>
      </section>
    </fieldset>
    <section className="admin-section"><h2>İçerik önizlemesi</h2><p>Kaydedilmemiş değişiklikleri de gösterir. Ürün bölümleri mağazanın güncel kataloğundan gelir.</p>
      <div className="editorial-actions"><button aria-pressed={mobile} onClick={()=>setMobile(true)}>Mobil önizleme</button><button aria-pressed={!mobile} onClick={()=>setMobile(false)}>Masaüstü önizleme</button></div>
      <div className="editorial-preview" data-mobile={mobile}>
        <strong className="editorial-preview-brand">{brand.name}</strong>
        {draft.sections.map(key=><div key={key} className={`editorial-preview-section editorial-preview-${key}`}>
          {key==="hero"?<><div><h2>{draft.hero.title}</h2><p>{draft.hero.text}</p><strong>{draft.hero.label} →</strong></div><div className="editorial-preview-photo"><Picture value={draft.hero.image} /></div></>:key==="categories"?<><h3>Kategoriler</h3><div className="editorial-preview-categories">{previewCategories.map(c=><div key={c.slug}><Picture value={draft.categories.find(x=>x.slug===c.slug)?.image??blankImage()} /><strong>{c.name}</strong></div>)}</div></>:key==="stories"?<>{draft.stories.length?draft.stories.map((s,i)=><div className="editorial-preview-story" key={i}><Picture value={s.image} /><h3>{s.title}</h3><p>{s.text}</p></div>):<p>Mevcut kategori tanıtımları</p>}</>:<p>{sectionLabels[key]} · katalog ürünleri</p>}
        </div>)}
      </div>
    </section>
  </>;
}
