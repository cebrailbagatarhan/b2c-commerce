"use client";

import Link from "next/link";
import { useEffect, useState, type FormEvent } from "react";
import { adminGet, adminMutation } from "../../lib/admin-client";
import type { BulkResponse, StaffOption } from "../../lib/fulfilment";
import { downloadReportFile } from "../../lib/report-download";
import "../fulfilment.css";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money, date } from "./admin-format";
import { orderStatus, type OrderPage } from "../../lib/order-operations";

export function OrdersScreen() {
  const [query,setQuery]=useState("");const [page,setPage]=useState(0);
  const {data,...state}=useAdminData<OrderPage>(`order-search?${query}&page=${page}`);
  const [selected,setSelected]=useState<Set<string>>(new Set());
  const [staffOptions,setStaffOptions]=useState<StaffOption[] | null>(null);
  const [target,setTarget]=useState("");
  const [bulkBusy,setBulkBusy]=useState(false);
  const [bulkError,setBulkError]=useState("");
  const [bulkResult,setBulkResult]=useState<BulkResponse | null>(null);
  function filter(event:FormEvent<HTMLFormElement>) {
    event.preventDefault();const form=new FormData(event.currentTarget);const params=new URLSearchParams();
    for(const key of ["q","status","from","to"]) { const value=String(form.get(key)||"");if(value)params.set(key,value); }
    setPage(0);setSelected(new Set());setBulkResult(null);setQuery(params.toString());
  }
  // The staff list is only requested once the user selects something.
  useEffect(()=>{
    if(selected.size===0||staffOptions)return;
    let active=true;
    void adminGet<StaffOption[]>("assignable-staff").then(list=>{if(active)setStaffOptions(list);}).catch(reason=>{if(active)setBulkError(reason instanceof Error?reason.message:"Personel listesi yüklenemedi.");});
    return ()=>{active=false;};
  },[selected.size,staffOptions]);
  const keys=data?.items.map(o=>o.orderKey)??[];
  const allSelected=keys.length>0&&keys.every(k=>selected.has(k));
  function toggle(key:string){setSelected(current=>{const next=new Set(current);if(next.has(key))next.delete(key);else next.add(key);return next;});}
  function toggleAll(){setSelected(allSelected?new Set():new Set(keys));}
  async function assign(){
    if(bulkBusy||!data||!selected.size)return;
    const staffId=target===""?null:Number(target);
    setBulkBusy(true);setBulkError("");setBulkResult(null);
    try{
      const items=data.items.filter(o=>selected.has(o.orderKey)).map(o=>({key:o.orderKey,version:o.assignmentVersion??0}));
      const result=await adminMutation<BulkResponse>("orders/bulk/assignment",{staffId,items});
      setBulkResult(result);setSelected(new Set(result.results.filter(r=>!r.ok).map(r=>r.key)));state.reload();
    }catch(reason){setBulkError(reason instanceof Error?reason.message:"Toplu atama başarısız.");}
    finally{setBulkBusy(false);}
  }
  async function exportCsv(){
    if(bulkBusy)return;
    setBulkBusy(true);setBulkError("");
    try{
      const response=await fetch(`/api/admin/order-search/export?${query}`,{credentials:"include",cache:"no-store"});
      if(!response.ok){let message=`İstek başarısız: ${response.status}`;try{const payload=await response.json() as {error?:string};if(payload.error)message=payload.error;}catch{}throw new Error(message);}
      downloadReportFile("siparisler","csv",await response.blob());
    }catch(reason){setBulkError(reason instanceof Error?reason.message:"CSV indirilemedi.");}
    finally{setBulkBusy(false);}
  }
  return <section className="admin-section">
    <div className="admin-section-heading"><div><span>Sipariş operasyonu</span><h1>Son siparişler</h1></div><small>{data?.total ?? "…"} kayıt</small></div>
    <form className="ops-filters" onSubmit={filter}><label>Sipariş veya e-posta<input name="q" maxLength={120} type="search" /></label><label>Sipariş durumu<select name="status"><option value="">Tümü</option>{["PAID","AWAITING_PAYMENT","PAYMENT_REVIEW","CANCELLED","EXPIRED"].map(s=><option key={s} value={s}>{orderStatus[s]}</option>)}</select></label><label>Başlangıç tarihi<input name="from" type="date" /></label><label>Bitiş tarihi<input name="to" type="date" /></label><button className="primary-action" type="submit">Filtrele</button></form>
    <div className="ops-assignment">
      <button className="table-action" type="button" disabled={bulkBusy} onClick={()=>void exportCsv()}>Filtrelenmiş listeyi CSV indir</button>
      <small className="admin-note">CSV en fazla 5000 sipariş içerir; müşteri e-postası dışarı aktarılmaz.</small>
    </div>
    {selected.size>0&&<div className="ops-assignment" role="group" aria-label="Toplu sorumlu atama">
      <strong>{selected.size} sipariş seçildi</strong>
      <label>Sorumlu personel<select value={target} onChange={e=>setTarget(e.target.value)} disabled={bulkBusy||!staffOptions}><option value="">Sorumluyu kaldır</option>{(staffOptions??[]).map(s=><option key={s.id} value={s.id}>{s.displayName??s.email}</option>)}</select></label>
      <button className="primary-action" type="button" disabled={bulkBusy||!staffOptions} onClick={()=>void assign()}>Seçilenlere ata</button>
      <button className="table-action" type="button" disabled={bulkBusy} onClick={()=>setSelected(new Set())}>Seçimi temizle</button>
    </div>}
    {bulkError&&<p role="alert" className="admin-alert">{bulkError}</p>}
    {bulkResult&&<div role="status"><p>{bulkResult.succeeded} sipariş güncellendi, {bulkResult.failed} sipariş güncellenemedi.</p>{bulkResult.failed>0&&<ul>{bulkResult.results.filter(r=>!r.ok).map(r=><li key={r.key}>{r.key}: {r.reason}</li>)}</ul>}</div>}
    {!data ? <AdminLoadState {...state} /> : <><div className="table-wrap" tabIndex={0}><table><thead><tr><th><input className="wh-check" type="checkbox" checked={allSelected} onChange={toggleAll} aria-label="Sayfadaki tüm siparişleri seç" /></th><th>Sipariş</th><th>Üye</th><th>Durum</th><th>Gönderim</th><th>Sorumlu</th><th>Tutar</th><th>Tarih</th></tr></thead><tbody>{data.items.map(o=><tr key={o.orderKey}><td><input className="wh-check" type="checkbox" checked={selected.has(o.orderKey)} onChange={()=>toggle(o.orderKey)} aria-label={`${o.orderKey} siparişini seç`} /></td><td><Link href={`/siparisler/${encodeURIComponent(o.orderKey)}`}>{o.orderKey}</Link></td><td>{o.email}</td><td>{orderStatus[o.status]??o.status}</td><td>{orderStatus[o.fulfilmentStatus]??o.fulfilmentStatus}</td><td>{o.assigneeEmail??"—"}</td><td>{money(o.grandTotal)}</td><td>{date(o.createdAt)}</td></tr>)}{!data.items.length&&<tr><td colSpan={8}>Bu filtrelerle sipariş bulunamadı.</td></tr>}</tbody></table></div><div className="ops-pagination"><button disabled={page===0} onClick={()=>{setPage(p=>p-1);setSelected(new Set());}}>Önceki</button><span>Sayfa {page+1} · {data.total} kayıt</span><button disabled={(page+1)*data.size>=data.total} onClick={()=>{setPage(p=>p+1);setSelected(new Set());}}>Sonraki</button></div></>}
  </section>;
}
