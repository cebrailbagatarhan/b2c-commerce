"use client";

import Link from "next/link";
import { taskStatus, type PickList } from "../../lib/fulfilment";
import "../fulfilment.css";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

export function PickListScreen({ listKey }: { listKey: string }) {
  const { data, ...state } = useAdminData<PickList>(`fulfilment/pick-lists/${encodeURIComponent(listKey)}`);
  if (!data) return <AdminLoadState {...state} />;
  const units = data.lines.reduce((sum, line) => sum + line.totalQuantity, 0);
  return (
    <section className="admin-section">
      <Link className="wh-no-print" href="/depo">← Depo kuyruğu</Link>
      <div className="admin-section-heading">
        <div><span>Toplama listesi</span><h1>Toplama listesi · {data.orders.length} sipariş</h1></div>
        <button className="primary-action wh-no-print" type="button" onClick={() => window.print()}>Yazdır</button>
      </div>
      <p>{date(data.createdAt)} · {data.createdByEmail ?? "Eski personel"} · Toplam {units} adet · {data.lines.length} farklı ürün</p>
      {data.lines.length > 0 && <p className="wh-no-print"><Link className="table-action" href={`/etiketler?${data.lines.map((line) => `codes=${encodeURIComponent(line.skuCode)}`).join("&")}`}>Barkod etiketi yazdır</Link></p>}
      <p className="admin-note">Depo konumu bilgisi tutulmaz; ürünler SKU ve ada göre listelenir. Listeden sonra iptal edilen veya sevk edilen siparişler dışarıda bırakılır.</p>
      {data.dropped.length > 0 && (
        <p className="admin-alert" role="status">Listeden çıkarıldı: {data.dropped.map((item) => `${item.orderKey} (${item.reason})`).join(", ")}</p>
      )}
      <div className="table-wrap" tabIndex={0}>
        <table className="wh-print-table">
          <thead><tr><th>Toplandı</th><th>SKU</th><th>Ürün</th><th>Barkod</th><th>Toplam</th><th>Siparişler</th></tr></thead>
          <tbody>
            {data.lines.map((line) => (
              <tr key={line.skuCode}>
                <td><span className="wh-tickbox" aria-hidden="true" /></td>
                <td>{line.skuCode}</td>
                <td>{line.productName}</td>
                <td>{line.barcode ?? "—"}</td>
                <td><strong>{line.totalQuantity}</strong></td>
                <td>{line.orders.map((part) => `${part.orderKey} ×${part.quantity}`).join(", ")}</td>
              </tr>
            ))}
            {!data.lines.length && <tr><td colSpan={6}>Listede toplanacak ürün kalmadı.</td></tr>}
          </tbody>
        </table>
      </div>
      <h2>Siparişler</h2>
      <ul>
        {data.orders.map((order) => (
          <li key={order.orderKey}>
            <Link href={`/depo/${encodeURIComponent(order.orderKey)}`}>{order.orderKey}</Link> · {taskStatus[order.taskStatus] ?? order.taskStatus}{order.assigneeEmail ? ` · ${order.assigneeEmail}` : ""}
          </li>
        ))}
      </ul>
    </section>
  );
}
