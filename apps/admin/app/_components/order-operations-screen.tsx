"use client";
import Link from "next/link";
import { useState,type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { orderStatus,returnStatus,type OrderOperations } from "../../lib/order-operations";
import { AdminLoadState,useAdminData } from "./admin-data";
import { useStaff } from "./admin-shell";
import { money,date } from "./admin-format";
import { unitLabel } from "../../lib/variants";
import { OrderExportBlock } from "./order-export-block";
import { CarrierShipmentBlock } from "./carrier-shipment-block";
import { CannedReplyPicker } from "./canned-reply-picker";
import { GoodwillRefund } from "./goodwill-refund";

function Address({value}:{value:Record<string,unknown>}) {
 const fields=["recipientName","phone","addressLine1","addressLine2","district","city","postalCode"];
 return <address>{fields.map(k=>typeof value?.[k]==="string"&&value[k]?<div key={k}>{String(value[k])}</div>:null)}</address>;
}
export function OrderOperationsScreen({orderKey}:{orderKey:string}) {
 const path=`orders/${encodeURIComponent(orderKey)}`;const {data,...state}=useAdminData<OrderOperations>(path);const staff=useStaff();
 const [busy,setBusy]=useState(false);const [error,setError]=useState("");const [note,setNote]=useState("");const [requestKey,setRequestKey]=useState("");
 async function mutate(suffix:string,body:unknown,onSuccess?:()=>void){if(busy)return;setBusy(true);setError("");try{await adminMutation(`${path}/${suffix}`,body);onSuccess?.();state.reload();}catch(e){setError(e instanceof Error?e.message:"İşlem başarısız.");}finally{setBusy(false);}}
 function addNote(e:FormEvent){e.preventDefault();const key=requestKey||crypto.randomUUID();setRequestKey(key);void mutate("notes",{requestKey:key,body:note},()=>{setNote("");setRequestKey("");});}
 if(!data)return <AdminLoadState {...state}/>;
 const d=data.detail;
 return <div className="ops-stack"><section className="admin-section"><Link href="/siparisler">← Siparişler</Link><div className="admin-section-heading"><div><span>Sipariş detayı</span><h1>{orderKey}</h1><p>{data.customerEmail}</p></div><strong>{money(d.order.grandTotal)}</strong></div><p>{orderStatus[d.order.status]??d.order.status} · {orderStatus[d.order.fulfilmentStatus]??d.order.fulfilmentStatus} · {date(d.order.createdAt)}</p>{error&&<p role="alert" className="admin-alert">{error}</p>}<div className="ops-assignment"><span>Sorumlu: {data.assignment.email??"Atanmadı"}</span>{(!data.assignment.staffId||data.assignment.staffId===staff.id)&&<button className="table-action" disabled={busy} onClick={()=>void mutate("assignment",{version:data.assignment.version,claim:!data.assignment.staffId})}>{data.assignment.staffId?"Sorumluluğu bırak":"Üzerime al"}</button>}<button className="table-action" disabled={busy} onClick={state.reload}>Yenile</button></div></section>
 <section className="admin-section"><h2>Ürünler</h2><div className="table-wrap" tabIndex={0}><table><thead><tr><th>Ürün</th><th>SKU</th><th>Adet</th><th>Tutar</th></tr></thead><tbody>{d.lines.map(l=><tr key={l.lineNo}><td>{l.productName}</td><td>{l.skuCode}</td><td>{l.quantity}{l.saleUnit&&l.saleUnit!=="ADET"?<small> · {unitLabel(l.saleUnit,l.packageQuantity??undefined)}</small>:null}</td><td>{money(l.gross)}</td></tr>)}</tbody></table></div></section>
 <section className="admin-section ops-addresses"><div><h2>Teslimat adresi</h2><Address value={data.addresses.shipping}/></div><div><h2>Fatura adresi</h2><Address value={data.addresses.billing}/></div></section>
 <section className="admin-section"><h2>Ödeme, kargo ve fatura</h2><p>{d.invoice.message}</p><ul>{data.payments.map((p,i)=><li key={i}>{p.status} · {money(p.amount)} · {date(p.createdAt)}</li>)}</ul>{!data.payments.length&&<p>Ödeme denemesi yok.</p>}<ul>{d.shipments.map(s=><li key={s.id}>{s.carrierName} · {orderStatus[s.status]??s.status} · {s.trackingNumber??"Takip numarası girilmedi"}</li>)}</ul>{!d.shipments.length&&<p>Sevkiyat kaydı yok.</p>}</section>
 <OrderExportBlock orderKey={orderKey}/>
 <CarrierShipmentBlock orderKey={orderKey} variant="order"/>
 <section className="admin-section"><h2>İade talepleri</h2>{data.returns.requests.map(r=><p key={r.returnKey}><Link href={`/iadeler/${encodeURIComponent(r.returnKey)}`}>{r.returnKey}</Link> · {returnStatus[r.status]}</p>)}{!data.returns.requests.length&&<p>İade talebi yok.</p>}</section>
 <GoodwillRefund orderKey={orderKey}/>
 <section className="admin-section"><h2>Personel notları</h2><p className="admin-note">Bu notlar yalnız yetkili personele görünür.</p><form className="ops-form" onSubmit={addNote}><label>İç not<textarea value={note} maxLength={2000} required disabled={busy} onChange={e=>{setNote(e.target.value);setRequestKey("");}}/></label><CannedReplyPicker label="Not için hazır yanıt" orderKey={orderKey} onInsert={text=>{setNote(text);setRequestKey("");}}/><button className="primary-action" disabled={busy||!note.trim()}>Not ekle</button></form><ol className="ops-timeline">{data.notes.map(n=><li key={n.id}><p className="ops-text">{n.body}</p><small>{n.staffEmail??"Eski personel"} · {date(n.createdAt)}</small></li>)}</ol></section>
 <section className="admin-section"><h2>İşlem geçmişi</h2><ol className="ops-timeline">{d.events.map((e,i)=><li key={i}><p>{e.message}</p><small>{e.actorType} · {date(e.createdAt)}</small></li>)}</ol>{!d.events.length&&<p>Henüz işlem yok.</p>}</section></div>;
}
