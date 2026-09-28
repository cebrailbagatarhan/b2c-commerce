"use client";

import Link from "next/link";
import { useState, type FormEvent } from "react";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money, date } from "./admin-format";
import { orderStatus, type OrderPage } from "../../lib/order-operations";

export function OrdersScreen() {
  const [query,setQuery]=useState("");const [page,setPage]=useState(0);
  const {data,...state}=useAdminData<OrderPage>(`order-search?${query}&page=${page}`);
  function filter(event:FormEvent<HTMLFormElement>) {
    event.preventDefault();const form=new FormData(event.currentTarget);const params=new URLSearchParams();
    for(const key of ["q","status","from","to"]) { const value=String(form.get(key)||"");if(value)params.set(key,value); }
    setPage(0);setQuery(params.toString());
  }
  return <section className="admin-section">
    <div className="admin-section-heading"><div><span>Sipariş operasyonu</span><h1>Son siparişler</h1></div><small>{data?.total ?? "…"} kayıt</small></div>
    <form className="ops-filters" onSubmit={filter}><label>Sipariş veya e-posta<input name="q" maxLength={120} type="search" /></label><label>Sipariş durumu<select name="status"><option value="">Tümü</option>{["PAID","AWAITING_PAYMENT","PAYMENT_REVIEW","CANCELLED","EXPIRED"].map(s=><option key={s} value={s}>{orderStatus[s]}</option>)}</select></label><label>Başlangıç tarihi<input name="from" type="date" /></label><label>Bitiş tarihi<input name="to" type="date" /></label><button className="primary-action" type="submit">Filtrele</button></form>
    {!data ? <AdminLoadState {...state} /> : <><div className="table-wrap"><table><thead><tr><th>Sipariş</th><th>Üye</th><th>Durum</th><th>Gönderim</th><th>Tutar</th><th>Tarih</th></tr></thead><tbody>{data.items.map(o=><tr key={o.orderKey}><td><Link href={`/siparisler/${encodeURIComponent(o.orderKey)}`}>{o.orderKey}</Link></td><td>{o.email}</td><td>{orderStatus[o.status]??o.status}</td><td>{orderStatus[o.fulfilmentStatus]??o.fulfilmentStatus}</td><td>{money(o.grandTotal)}</td><td>{date(o.createdAt)}</td></tr>)}{!data.items.length&&<tr><td colSpan={6}>Bu filtrelerle sipariş bulunamadı.</td></tr>}</tbody></table></div><div className="ops-pagination"><button disabled={page===0} onClick={()=>setPage(p=>p-1)}>Önceki</button><span>Sayfa {page+1} · {data.total} kayıt</span><button disabled={(page+1)*data.size>=data.total} onClick={()=>setPage(p=>p+1)}>Sonraki</button></div></>}
  </section>;
}
