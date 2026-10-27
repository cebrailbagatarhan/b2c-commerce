"use client";
import Link from "next/link";
import { useAdminData } from "./admin-data";
type WorkQueue={computedAt:string;groups:{key:string;title:string;description:string;count:number;href:string;items:{label:string;href:string}[]}[]};
export function DailyWork(){
  const {data,loading,error,reload}=useAdminData<WorkQueue>("work-queue");
  return <section className="admin-section daily-work" aria-label="Günlük iş listesi" aria-busy={loading}>
    <div className="admin-section-heading"><div><span>Bugün yapılacaklar</span><h2>Günlük iş listesi</h2></div><button className="table-action" disabled={loading} onClick={reload}>İş listesini yenile</button></div>
    {loading&&<p role="status">İş listesi yükleniyor…</p>}
    {error&&<p role="alert">{error}</p>}
    {data&&<><p className="admin-note">Son kontrol: {new Date(data.computedAt).toLocaleString("tr-TR",{timeZone:"Europe/Istanbul"})}. Yalnız yetkili olduğunuz işler gösterilir.</p>
      <div className="daily-work-grid">{data.groups.map(group=><article key={group.key}><h3>{group.title}</h3><strong className="daily-work-count">{group.count}</strong><p>{group.description}</p>
        {group.count===0?<p>Bekleyen iş yok.</p>:<ul>{group.items.map((item,index)=><li key={`${item.href}-${index}`}><Link href={item.href} prefetch={false}>{item.label}</Link></li>)}</ul>}
        <Link href={group.href} prefetch={false}>İlgili bölümü aç →</Link></article>)}</div></>}
  </section>;
}
