"use client";

import Link from "next/link";
import { useAdminData } from "./admin-data";
import { date } from "./admin-format";
import { exportStatusLabels, type OrderExportDetail } from "./order-export-types";

/** Small read-only block for the order detail page; actions live on /erp-aktarim. */
export function OrderExportBlock({ orderKey }: { orderKey: string }) {
  const { data, loading, error } = useAdminData<OrderExportDetail>(`order-exports/${encodeURIComponent(orderKey)}`);
  return <section className="admin-section" aria-label="ERP aktarım durumu">
    <h2>ERP aktarımı</h2>
    {loading ? <p role="status">Aktarım durumu yükleniyor…</p>
      : error || !data ? <p className="admin-note">Aktarım durumu okunamadı.</p>
      : !data.job ? <p className="admin-note">Bu sipariş için ERP aktarım kaydı yok (yalnız ödenmiş siparişler aktarılır).</p>
      : <>
        <p>{exportStatusLabels[data.job.status] ?? data.job.status}{data.job.exportMethod === "MANUAL" ? " (elle)" : ""} · Deneme: {data.job.attempts}</p>
        {data.job.erpDocumentRef && <p className="admin-note">ERP belge no: {data.job.erpDocumentRef}{data.job.exportedAt ? ` · ${date(data.job.exportedAt)}` : ""}</p>}
        {data.job.lastError && data.job.status !== "EXPORTED" && <p className="admin-note">Son hata: {data.job.lastError}</p>}
        {!data.gatewayEnabled && data.job.status !== "EXPORTED" && <p className="admin-note">ERP bağlantısı yapılandırılmadı; sipariş sırada bekliyor.</p>}
        <Link href="/erp-aktarim">Aktarım ekranında aç</Link>
      </>}
  </section>;
}
