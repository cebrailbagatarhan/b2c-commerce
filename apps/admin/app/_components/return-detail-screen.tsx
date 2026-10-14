"use client";
import Link from "next/link";
import {useState,type FormEvent} from "react";
import {adminMutation} from "../../lib/admin-client";
import {returnStatus,returnReason,type ReturnRequest} from "../../lib/order-operations";
import {AdminLoadState,useAdminData} from "./admin-data";
import {date} from "./admin-format";
import {RefundPanel} from "./refund-panel";
export function ReturnDetailScreen({returnKey}:{returnKey:string}){
 const {data,...state}=useAdminData<ReturnRequest>(`returns/${encodeURIComponent(returnKey)}`);const [busy,setBusy]=useState(false);const [error,setError]=useState("");
 async function update(e:FormEvent<HTMLFormElement>){e.preventDefault();if(busy||!data)return;const form=new FormData(e.currentTarget);setBusy(true);setError("");try{await adminMutation(`returns/${encodeURIComponent(returnKey)}/transition`,{version:data.version,status:form.get("status"),message:form.get("message")});state.reload();}catch(e){setError(e instanceof Error?e.message:"İşlem başarısız.");}finally{setBusy(false);}}
 if(!data)return <AdminLoadState {...state}/>;
 return <section className="admin-section"><Link href="/iadeler">← İade talepleri</Link><div className="admin-section-heading"><div><span>İade detayı</span><h1>{returnKey}</h1></div></div><p><Link href={`/siparisler/${encodeURIComponent(data.orderKey)}`}>{data.orderKey}</Link> · {returnStatus[data.status]}</p><p>{returnReason[data.reason]}</p><p className="ops-text">{data.comment}</p><p className="admin-note" id="refund-note">{data.refundStatus==="WAITING_PROVIDER"?"Ürünler teslim alındı; para iadesi sağlayıcı bağlantısını bekliyor.":data.refundStatus==="PROCESSING"?"Para iadesi işleniyor.":data.refundStatus==="REFUNDED"?"Para iadesi tamamlandı.":"Bu işlem otomatik para iadesi veya stok artışı yapmaz."}</p><div className="table-wrap"><table><thead><tr><th>Ürün</th><th>SKU</th><th>İade adedi</th></tr></thead><tbody>{data.lines.map(l=><tr key={l.lineNo}><td>{l.productName}</td><td>{l.skuCode}</td><td>{l.quantity}</td></tr>)}</tbody></table></div>{error&&<p className="admin-alert" role="alert">{error}</p>}
 {["SUBMITTED","APPROVED"].includes(data.status)&&<form className="ops-form" onSubmit={update}><label>Yeni durum<select name="status" disabled={busy}>{data.status==="SUBMITTED"?<><option value="APPROVED">Onayla</option><option value="REJECTED">Reddet</option></>:<option value="RECEIVED">Talepteki ürünlerin tamamı teslim alındı</option>}</select></label><label>Müşteriye görünen açıklama<textarea name="message" maxLength={1000} disabled={busy}/></label><p className="admin-note">Ret için açıklama gerekir. Teslim alma işlemini yalnız listedeki bütün ürünler kontrol edildiyse kaydedin.</p><button className="primary-action" disabled={busy}>Durumu kaydet</button></form>}
 {["APPROVED","RECEIVED"].includes(data.status)&&<RefundPanel returnKey={returnKey}/>}<button className="table-action" disabled={busy} onClick={state.reload}>Güncel kaydı yükle</button><h2>Talep geçmişi</h2><ol className="ops-timeline">{data.events.map((e,i)=><li key={i}><strong>{returnStatus[e.status]}</strong><p className="ops-text">{e.message}</p><small>{date(e.createdAt)}</small></li>)}</ol></section>;
}
