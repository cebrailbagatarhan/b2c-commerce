"use client";
import Link from "next/link";
import { useState } from "react";
import { adminMutation } from "../../lib/admin-client";
import "../fulfilment.css";
import type { BulkResponse } from "../../lib/fulfilment";
import {returnStatus,returnReason,type ReturnQueue} from "../../lib/order-operations";
import {AdminLoadState,useAdminData} from "./admin-data";
import {date} from "./admin-format";
export function ReturnsScreen(){const [status,setStatus]=useState("");const [page,setPage]=useState(0);const {data,...state}=useAdminData<ReturnQueue>(`returns?status=${status}&page=${page}`);
 const [selected,setSelected]=useState<Set<string>>(new Set());const [busy,setBusy]=useState(false);const [error,setError]=useState("");const [result,setResult]=useState<BulkResponse|null>(null);
 const approved=data?.items.filter(r=>r.status==="APPROVED")??[];
 const allSelected=approved.length>0&&approved.every(r=>selected.has(r.returnKey));
 function toggle(key:string){setSelected(current=>{const next=new Set(current);if(next.has(key))next.delete(key);else next.add(key);return next;});}
 async function receive(){
  if(busy||!data||!selected.size)return;setBusy(true);setError("");setResult(null);
  try{
   const items=data.items.filter(r=>selected.has(r.returnKey)).map(r=>({key:r.returnKey,version:r.version??0}));
   const response=await adminMutation<BulkResponse>("returns/bulk/receive",{items});
   setResult(response);setSelected(new Set(response.results.filter(r=>!r.ok).map(r=>r.key)));state.reload();
  }catch(reason){setError(reason instanceof Error?reason.message:"Toplu teslim alma başarısız.");}
  finally{setBusy(false);}
 }
 return <section className="admin-section"><div className="admin-section-heading"><div><span>Satış sonrası</span><h1>İade talepleri</h1></div></div><p className="admin-note">Ürün kabulü ve para iadesi ayrı işlemlerdir. Gerçek para iadesi bağlantısı henüz açık değil.</p><label className="invoice-filter">İade durumu<select value={status} onChange={e=>{setStatus(e.target.value);setPage(0);setSelected(new Set());setResult(null);}}><option value="">Tümü</option>{Object.entries(returnStatus).map(([v,l])=><option value={v} key={v}>{l}</option>)}</select></label>
 {selected.size>0&&<div className="ops-assignment" role="group" aria-label="Toplu teslim alma"><strong>{selected.size} talep seçildi</strong><button className="primary-action" type="button" disabled={busy} onClick={()=>void receive()}>Seçilenleri teslim alındı yap</button><button className="table-action" type="button" disabled={busy} onClick={()=>setSelected(new Set())}>Seçimi temizle</button></div>}
 {error&&<p role="alert" className="admin-alert">{error}</p>}
 {result&&<div role="status"><p>{result.succeeded} talep teslim alındı, {result.failed} talep işlenemedi.</p>{result.failed>0&&<ul>{result.results.filter(r=>!r.ok).map(r=><li key={r.key}>{r.key}: {r.reason}</li>)}</ul>}</div>}
 {!data?<AdminLoadState {...state}/>:<><div className="table-wrap" tabIndex={0}><table><thead><tr><th><input className="wh-check" type="checkbox" checked={allSelected} disabled={!approved.length} onChange={()=>setSelected(allSelected?new Set():new Set(approved.map(r=>r.returnKey)))} aria-label="Onaylı iade taleplerini seç" /></th><th>Talep</th><th>Sipariş</th><th>Neden</th><th>Durum</th><th>Tarih</th></tr></thead><tbody>{data.items.map(r=><tr key={r.returnKey}><td>{r.status==="APPROVED"?<input className="wh-check" type="checkbox" checked={selected.has(r.returnKey)} onChange={()=>toggle(r.returnKey)} aria-label={`${r.returnKey} talebini seç`} />:null}</td><td><Link href={`/iadeler/${encodeURIComponent(r.returnKey)}`}>{r.returnKey}</Link></td><td><Link href={`/siparisler/${encodeURIComponent(r.orderKey)}`}>{r.orderKey}</Link></td><td>{returnReason[r.reason]}</td><td>{returnStatus[r.status]}</td><td>{date(r.createdAt)}</td></tr>)}{!data.items.length&&<tr><td colSpan={6}>Bu durumda iade talebi yok.</td></tr>}</tbody></table></div><div className="ops-pagination"><button disabled={page===0} onClick={()=>{setPage(p=>p-1);setSelected(new Set());}}>Önceki</button><span>Sayfa {page+1} · {data.total} kayıt</span><button disabled={(page+1)*data.size>=data.total} onClick={()=>{setPage(p=>p+1);setSelected(new Set());}}>Sonraki</button></div></>}</section>;
}
