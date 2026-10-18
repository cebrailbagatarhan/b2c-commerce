"use client";

import "../health.css";
import { feedExclusionLabels, feedReasonLabel, feedStateText, feedWarningLabels, type GoogleMerchantFeedStatus } from "../../lib/sales-feeds";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

function ReasonTable({ title, reasons, labels }: { title: string; reasons: Record<string, number>; labels: Record<string, string> }) {
  const rows = Object.entries(reasons).sort((a, b) => b[1] - a[1]);
  return (
    <>
      <h3>{title}</h3>
      <div className="table-wrap" tabIndex={0}>
        <table>
          <thead><tr><th>Neden</th><th>SKU</th></tr></thead>
          <tbody>
            {rows.map(([code, count]) => <tr key={code}><td>{feedReasonLabel(labels, code)}</td><td>{count}</td></tr>)}
            {rows.length === 0 && <tr><td colSpan={2}>Kayıt yok.</td></tr>}
          </tbody>
        </table>
      </div>
    </>
  );
}

export function SalesFeedsScreen() {
  const { data: status, ...state } = useAdminData<GoogleMerchantFeedStatus>("feeds/google-merchant");
  if (!status) return <AdminLoadState {...state} />;
  const level = status.error ? "critical" : status.active ? (status.truncated ? "warning" : "ok") : "warning";
  return (
    <section className="admin-section" id="admin-sales-feeds">
      <div className="admin-section-heading">
        <div><span>Satış kanalları</span><h1>Google Merchant Center ürün akışı</h1></div>
        <span className={`health-pill ${level}`}>{feedStateText(status)}</span>
        <button className="table-action" type="button" onClick={state.reload}>Yenile</button>
      </div>
      <p className="admin-note">
        Akış yalnız yayındaki, fiyatlı herkese açık katalogdan üretilir; ERP istek anında sorgulanmaz ve sonuç {status.cacheSeconds} saniye bellekte tutulur.
        Adres: <code>/feeds/google-merchant.xml</code>{status.tokenRequired ? " (?token= zorunlu; değer ortam değişkeninde, burada gösterilmez)" : " (belirteç tanımlı değil, herkese açık)"}.
        Bu sayfa salt okunurdur; ayarlar sunucu ortam değişkenleriyle yapılır.
      </p>
      {status.active && !status.error && (
        <>
          <p className="admin-note">
            Son oluşturma: {date(status.generatedAt)} · Akıştaki SKU: <strong>{status.itemCount}</strong> · Dışarıda kalan: <strong>{status.excludedCount}</strong>
            {" "}· Aday SKU: {status.totalCandidates}
          </p>
          <ReasonTable title="Dışarıda kalanlar" reasons={status.excluded} labels={feedExclusionLabels} />
          <ReasonTable title="Uyarılar (akışta yer alır)" reasons={status.warnings} labels={feedWarningLabels} />
        </>
      )}
      {status.error && <div className="admin-alert" role="alert">Akış oluşturulamadı; sunucu günlüklerine bakın. Önceki başarılı akış varsa sunulmaya devam eder.</div>}
    </section>
  );
}
