"use client";

import { type SalesForecast } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money, quality } from "./admin-format";
import { salesRows } from "../../lib/analytics-export";
import { ReportExportButtons } from "./report-export-buttons";

export function SalesScreen() {
  const { data: sales, ...state } = useAdminData<SalesForecast>("analytics/sales-forecast");
  if (!sales) return <AdminLoadState {...state} />;
  return (
    <section className="admin-section" id="admin-sales">
          <div className="admin-section-heading">
            <div><span>Satış tahmini</span><h1>Ödenmiş siparişlerden ağırlıklı hareketli ortalama</h1></div>
            <div className="inline-actions"><strong className="data-quality">{quality(sales.dataQuality)}</strong><ReportExportButtons name="satis-tahmini" rows={() => salesRows(sales)} /></div>
          </div>
          <div className="forecast-grid">
            <article><span>Gerçek ciro · 7 gün</span><strong>{money(sales.actualRevenue7d)}</strong></article>
            <article><span>Tahmin · sonraki 7 gün</span><strong>{sales.forecastRevenue7d === null ? "—" : money(sales.forecastRevenue7d)}</strong></article>
            <article><span>Tahmin · sonraki 30 gün</span><strong>{sales.forecastRevenue30d === null ? "—" : money(sales.forecastRevenue30d)}</strong></article>
            <article><span>Tahmini sipariş · 7 gün</span><strong>{sales.forecastOrders7d ?? "—"}</strong></article>
          </div>
          <p className="admin-note">{sales.note} Yöntem: {sales.method}; örnek: {sales.sampleDays} gün / {sales.paidOrdersInSample} ödenmiş sipariş.</p>
          <p className="admin-note">CSV, Excel (.xlsx) ve PDF, görüntülenen tahmin verilerini içerir. Hesaplanamayan tahminler boş bırakılır; tutarlar TRY cinsindedir.</p>
        </section>
  );
}
