"use client";

import { useMemo, useState } from "react";
import {
  excludedLabels, isoDay, periodLabel, reportQuery, salesReportRows,
  type DimensionRow, type ReportCoupons, type ReportDimension, type ReportGroup, type ReportOverview, type ReportPeriod, type ReportPromotions, type ReportReturns,
} from "../../lib/sales-report";
import { AdminLoadState, useAdminData } from "./admin-data";
import { money } from "./admin-format";
import { ReportExportButtons } from "./report-export-buttons";

const number = new Intl.NumberFormat("tr-TR", { maximumFractionDigits: 3 });
const percent = (value: number) => `%${new Intl.NumberFormat("tr-TR", { maximumFractionDigits: 2 }).format(value)}`;

function defaultRange() {
  const to = new Date();
  const from = new Date(to.getTime() - 29 * 86_400_000);
  return { from: isoDay(from), to: isoDay(to) };
}

/** Accessible bars: the value is always in text; the bar is decorative. */
function Bars({ title, items }: { title: string; items: { label: string; value: number; text: string }[] }) {
  const max = Math.max(...items.map((item) => item.value), 0);
  return (
    <figure className="report-chart" aria-label={title}>
      <figcaption>{title}</figcaption>
      <ul>
        {items.map((item) => (
          <li key={item.label}>
            <span className="report-chart-label">{item.label}</span>
            <span className="report-chart-track" aria-hidden="true"><span style={{ width: `${max > 0 ? Math.max(2, (item.value / max) * 100) : 0}%` }} /></span>
            <strong>{item.text}</strong>
          </li>
        ))}
      </ul>
    </figure>
  );
}

function LineChart({ series, group }: { series: ReportPeriod[]; group: string }) {
  const width = 640, height = 160, pad = 8;
  const max = Math.max(...series.map((p) => p.gross), 0);
  const step = series.length > 1 ? (width - pad * 2) / (series.length - 1) : 0;
  const points = series.map((p, i) => `${pad + i * step},${height - pad - (max > 0 ? (p.gross / max) * (height - pad * 2) : 0)}`).join(" ");
  const description = `Dönem bazında brüt ciro. En yüksek: ${money(max)}. ${series.length} dönem.`;
  return (
    <figure className="report-chart">
      <figcaption>Brüt ciro · {group === "month" ? "aylık" : group === "week" ? "haftalık" : "günlük"}</figcaption>
      <svg role="img" aria-label={description} viewBox={`0 0 ${width} ${height}`} className="report-line">
        <polyline points={points} fill="none" stroke="currentColor" strokeWidth="2" />
        {series.map((p, i) => <circle key={p.periodStart} cx={pad + i * step} cy={height - pad - (max > 0 ? (p.gross / max) * (height - pad * 2) : 0)} r="2.5" fill="currentColor"><title>{`${periodLabel(p.periodStart, group)}: ${money(p.gross)}`}</title></circle>)}
      </svg>
    </figure>
  );
}

function DimensionTable({ title, data }: { title: string; data: ReportDimension }) {
  const showCode = data.dimension === "product";
  return (
    <section aria-label={title}>
      <h3>{title}</h3>
      <Bars title={`${title} · brüt tutar`} items={data.rows.map((r) => ({ label: r.label, value: r.gross, text: money(r.gross) }))} />
      <div className="table-wrap" tabIndex={0}>
        <table>
          <thead><tr><th>Ad</th>{showCode && <th>SKU</th>}<th>Adet</th><th>Sipariş</th><th>İndirim</th><th>Net</th><th>KDV</th><th>Brüt</th><th>Pay</th></tr></thead>
          <tbody>
            {data.rows.map((r: DimensionRow) => (
              <tr key={`${r.id ?? "other"}-${r.label}`}>
                <td>{r.label}</td>{showCode && <td>{r.code ?? "—"}</td>}<td>{number.format(r.quantity)}</td><td>{r.orders ?? "—"}</td>
                <td>{money(r.discount)}</td><td>{money(r.net)}</td><td>{money(r.tax)}</td><td>{money(r.gross)}</td><td>{percent(r.sharePercent)}</td>
              </tr>
            ))}
            {data.rows.length === 0 && <tr><td colSpan={showCode ? 9 : 8}>Bu aralıkta satış yok.</td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function Report({ from, to, group, top, returnsBy }: { from: string; to: string; group: ReportGroup; top: number; returnsBy: "product" | "category" }) {
  const base = reportQuery(from, to);
  const overview = useAdminData<ReportOverview>(`analytics/sales-report/overview?${reportQuery(from, to, { group })}`);
  const categories = useAdminData<ReportDimension>(`analytics/sales-report/categories?${reportQuery(from, to, { top: String(top) })}`);
  const brands = useAdminData<ReportDimension>(`analytics/sales-report/brands?${reportQuery(from, to, { top: String(top) })}`);
  const products = useAdminData<ReportDimension>(`analytics/sales-report/products?${reportQuery(from, to, { top: String(top) })}`);
  const coupons = useAdminData<ReportCoupons>(`analytics/sales-report/coupons?${base}`);
  const promotions = useAdminData<ReportPromotions>(`analytics/sales-report/promotions?${base}`);
  const returns = useAdminData<ReportReturns>(`analytics/sales-report/returns?${reportQuery(from, to, { dimension: returnsBy, top: String(top) })}`);
  const all = [overview, categories, brands, products, coupons, promotions, returns];
  const loading = all.some((entry) => entry.loading);
  const failed = all.find((entry) => entry.error);
  if (failed && !loading) return <AdminLoadState loading={false} error={failed.error} reload={() => all.forEach((entry) => entry.reload())} />;
  if (!overview.data || !categories.data || !brands.data || !products.data || !coupons.data || !promotions.data || !returns.data) return <AdminLoadState loading error="" reload={() => undefined} />;
  const o = overview.data;
  const t = o.totals;
  return (
    <>
      <div className="admin-section-heading">
        <div><span>{from} – {to}</span><h2>Özet</h2></div>
        <ReportExportButtons name="satis-raporu" rows={() => salesReportRows(o, categories.data!, brands.data!, products.data!, coupons.data!, returns.data!, promotions.data!)} />
      </div>
      <div className="metric-grid">
        <article><span>Brüt ciro</span><strong>{money(t.gross)}</strong><small>{t.orders} ödenmiş sipariş</small></article>
        <article><span>Net ciro (KDV hariç)</span><strong>{money(t.net)}</strong><small>KDV {money(t.tax)}</small></article>
        <article><span>İndirim · Kargo</span><strong>{money(t.discount)}</strong><small>Kampanya {money(t.promotionDiscount ?? 0)} · Kupon {money(t.discount - (t.promotionDiscount ?? 0))} · Kargo {money(t.shipping)}</small></article>
        <article><span>Ortalama sepet</span><strong>{money(t.averageOrderValue)}</strong><small>Net {money(t.averageNetOrderValue)}</small></article>
        <article><span>Yeni müşteri</span><strong>{o.customers.newCustomers}</strong><small>Mevcut müşteri: {o.customers.returningCustomers}</small></article>
        <article><span>İade oranı</span><strong>{percent(returns.data.returnRatePercent)}</strong><small>{number.format(returns.data.returnedQuantity)} / {number.format(returns.data.soldQuantity)} adet</small></article>
      </div>
      <p className="admin-note" data-testid="report-definitions">
        Yalnız ödenmiş (PAID) siparişler sayılır; ödeme tarihine göre, Europe/Istanbul gün sınırlarıyla. İptal edilen, süresi dolan, ödeme bekleyen ve ödeme incelemesindeki siparişler dahil değildir
        ({Object.entries(o.excludedOrders).map(([status, count]) => `${excludedLabels[status] ?? status}: ${count}`).join(", ")} — aralıkta oluşturulan). Brüt = KDV dahil, indirim sonrası, kargo dahil sipariş toplamı; net = KDV hariç.
        Kategori/marka/ürün tutarları sipariş satırı anlık kayıtlarından gelir (kargo dağıtılmaz). Müşteri sayıları yalnız adettir. Dönem toplamlarındaki müşteri sayıları birbirine eklenmez.
      </p>
      <LineChart series={o.series} group={o.meta.group} />
      <div className="table-wrap" tabIndex={0}>
        <table>
          <thead><tr><th>Dönem</th><th>Sipariş</th><th>Ürün tutarı</th><th>İndirim</th><th>Kargo</th><th>Net</th><th>KDV</th><th>Brüt</th><th>Ort. sepet</th><th>Yeni</th><th>Mevcut</th></tr></thead>
          <tbody>
            {o.series.map((p) => (
              <tr key={p.periodStart}>
                <td>{periodLabel(p.periodStart, o.meta.group)}</td><td>{p.orders}</td><td>{money(p.merchandise)}</td><td>{money(p.discount)}</td><td>{money(p.shipping)}</td>
                <td>{money(p.net)}</td><td>{money(p.tax)}</td><td>{money(p.gross)}</td><td>{money(p.averageOrderValue)}</td><td>{p.newCustomers}</td><td>{p.returningCustomers}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <DimensionTable title="Kategori" data={categories.data} />
      <DimensionTable title="Marka" data={brands.data} />
      <DimensionTable title="Ürün / SKU" data={products.data} />
      <section aria-label="Kupon kullanımı">
        <h3>Kupon kullanımı</h3>
        <p className="admin-note">{coupons.data.couponOrders} / {coupons.data.paidOrders} sipariş kupon kullandı ({percent(coupons.data.couponOrderSharePercent)}). Toplam kupon indirimi: {money(coupons.data.totalDiscount)}.</p>
        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>Kupon</th><th>Sipariş</th><th>İndirim</th><th>Ort. indirim</th><th>Ürün tutarı</th><th>Brüt</th></tr></thead>
            <tbody>
              {coupons.data.rows.map((c) => <tr key={c.code}><td>{c.code}</td><td>{c.orders}</td><td>{money(c.discount)}</td><td>{money(c.averageDiscount)}</td><td>{money(c.merchandise)}</td><td>{money(c.gross)}</td></tr>)}
              {coupons.data.rows.length === 0 && <tr><td colSpan={6}>Bu aralıkta kupon kullanılmadı.</td></tr>}
            </tbody>
          </table>
        </div>
      </section>
      <section aria-label="Otomatik kampanyalar">
        <h3>Otomatik kampanyalar</h3>
        <p className="admin-note">{promotions.data.promotionOrders} / {promotions.data.paidOrders} sipariş otomatik kampanyadan yararlandı ({percent(promotions.data.promotionOrderSharePercent)}). Toplam kampanya indirimi: {money(promotions.data.totalDiscount)}. Yalnız toplamlar gösterilir; kampanya adı sipariş anındaki adıdır. Kupon raporu yalnız kupon payını içerir.</p>
        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>Kampanya</th><th>Sipariş</th><th>İndirim</th><th>Ort. indirim</th></tr></thead>
            <tbody>
              {promotions.data.rows.map((p) => <tr key={`${p.promotionId}-${p.name}`}><td>{p.name}</td><td>{p.orders}</td><td>{money(p.discount)}</td><td>{money(p.averageDiscount)}</td></tr>)}
              {promotions.data.rows.length === 0 && <tr><td colSpan={4}>Bu aralıkta otomatik kampanya kullanılmadı.</td></tr>}
            </tbody>
          </table>
        </div>
      </section>
      <section aria-label="İade oranı">
        <h3>İade oranı · {returnsBy === "product" ? "ürün" : "kategori"}</h3>
        <p className="admin-note">İade talebi adedi (reddedilen ve geri çekilen hariç) / satılan adet; aralıkta ödenen siparişlerin satırları için. Yalnız iade talebi olan kalemler listelenir.</p>
        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>Ad</th><th>Satılan</th><th>İade talebi</th><th>Oran</th></tr></thead>
            <tbody>
              {returns.data.rows.map((r) => <tr key={`${r.id}-${r.label}`}><td>{r.label}</td><td>{number.format(r.soldQuantity)}</td><td>{number.format(r.returnedQuantity)}</td><td>{percent(r.returnRatePercent)}</td></tr>)}
              {returns.data.rows.length === 0 && <tr><td colSpan={4}>Bu aralıkta iade talebi yok.</td></tr>}
            </tbody>
          </table>
        </div>
      </section>
    </>
  );
}

export function SalesReportScreen() {
  const initial = useMemo(defaultRange, []);
  const [draft, setDraft] = useState({ ...initial, group: "day" as ReportGroup, top: 10, returnsBy: "product" as "product" | "category" });
  const [applied, setApplied] = useState(draft);
  const days = Math.floor((Date.parse(draft.to) - Date.parse(draft.from)) / 86_400_000) + 1;
  const error = !draft.from || !draft.to ? "Başlangıç ve bitiş tarihi seçin."
    : days < 1 ? "Bitiş tarihi başlangıçtan önce olamaz."
    : days > 366 ? "Tarih aralığı en fazla 366 gün olabilir." : "";
  return (
    <section className="admin-section" id="admin-sales-report">
      <div className="admin-section-heading"><div><span>Satış raporları</span><h1>Satış raporları</h1></div></div>
      <form className="report-filters" onSubmit={(event) => { event.preventDefault(); if (!error) setApplied(draft); }}>
        <label>Başlangıç<input type="date" value={draft.from} onChange={(e) => setDraft({ ...draft, from: e.target.value })} /></label>
        <label>Bitiş<input type="date" value={draft.to} onChange={(e) => setDraft({ ...draft, to: e.target.value })} /></label>
        <label>Gruplama<select value={draft.group} onChange={(e) => setDraft({ ...draft, group: e.target.value as ReportGroup })}><option value="day">Günlük</option><option value="week">Haftalık</option><option value="month">Aylık</option></select></label>
        <label>İlk N<select value={draft.top} onChange={(e) => setDraft({ ...draft, top: Number(e.target.value) })}>{[5, 10, 20, 50].map((n) => <option key={n} value={n}>{n}</option>)}</select></label>
        <label>İade boyutu<select value={draft.returnsBy} onChange={(e) => setDraft({ ...draft, returnsBy: e.target.value as "product" | "category" })}><option value="product">Ürün</option><option value="category">Kategori</option></select></label>
        <button type="submit" className="primary-action" disabled={Boolean(error)}>Raporu getir</button>
      </form>
      {error && <p role="alert" className="admin-alert">{error}</p>}
      <Report from={applied.from} to={applied.to} group={applied.group} top={applied.top} returnsBy={applied.returnsBy} />
    </section>
  );
}
