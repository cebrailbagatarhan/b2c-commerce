"use client";

import { useState } from "react";
import "../health.css";
import { adminMutation } from "../../lib/admin-client";
import {
  anomalySourceLabels, anomalyTypeLabels, isStockType, severityLabels,
  type Anomaly, type AnomalyPage,
} from "../../lib/anomalies";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date, money } from "./admin-format";
import { useStaff } from "./admin-shell";

const num = new Intl.NumberFormat("tr-TR", { maximumFractionDigits: 3 });

function valueText(row: Anomaly, value: number | null) {
  if (value === null) return "—";
  return isStockType(row.type) ? num.format(value) : money(value);
}

function detailText(row: Anomaly) {
  if (row.type !== "SKU_DEACTIVATED_WITH_OPEN_ORDERS") return "";
  return `${row.detail.unfulfilledPaidOrders ?? 0} gönderilmemiş ödenmiş sipariş, ${row.detail.heldReservations ?? 0} açık rezervasyon`;
}

function ReviewForm({ row, onDone }: { row: Anomaly; onDone: () => void }) {
  const [open, setOpen] = useState(false);
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function submit() {
    if (busy) return;
    setBusy(true); setError("");
    try {
      await adminMutation(`analytics/catalog-anomalies/${row.id}/review`, { note: note.trim() || null });
      onDone();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "İşlem başarısız.");
    } finally { setBusy(false); }
  }
  if (!open) return <button type="button" className="table-action" onClick={() => setOpen(true)} aria-label={`${row.skuCode} uyarısını incele`}>İncelendi</button>;
  return (
    <div className="anomaly-review">
      <label>Not (isteğe bağlı)<textarea value={note} maxLength={500} rows={2} onChange={(e) => setNote(e.target.value)} /></label>
      <div className="inline-actions">
        <button type="button" className="primary-action" disabled={busy} onClick={() => void submit()}>İncelendi olarak işaretle</button>
        <button type="button" className="table-action" disabled={busy} onClick={() => setOpen(false)}>Vazgeç</button>
      </div>
      {error && <p role="alert">{error}</p>}
    </div>
  );
}

export function AnomalyScreen() {
  const staff = useStaff();
  const canReview = staff.roles.some((role) => ["ADMIN", "MANAGEMENT", "WAREHOUSE"].includes(role));
  const [filters, setFilters] = useState({ type: "", severity: "", reviewed: "UNREVIEWED", from: "", to: "" });
  const [page, setPage] = useState(0);
  const query = new URLSearchParams({ reviewed: filters.reviewed, page: String(page), size: "25" });
  for (const key of ["type", "severity", "from", "to"] as const) if (filters[key]) query.set(key, filters[key]);
  const { data, ...state } = useAdminData<AnomalyPage>(`analytics/catalog-anomalies?${query.toString()}`);
  const update = (patch: Partial<typeof filters>) => { setFilters({ ...filters, ...patch }); setPage(0); };
  return (
    <section className="admin-section" id="admin-anomalies">
      <div className="admin-section-heading"><div><span>Veri kalitesi</span><h1>Stok ve fiyat uyarıları</h1></div></div>
      <p className="admin-note">ERP senkronizasyonu ve panel düzenlemeleri sırasında eşiği aşan stok/fiyat değişiklikleri kaydedilir. Kayıt, değişikliği engellemez; yalnız inceleme içindir.{!canReview && " Bu ekranı yalnız görüntüleyebilirsiniz."}</p>
      <form className="report-filters" onSubmit={(event) => event.preventDefault()}>
        <label>Tür<select value={filters.type} onChange={(e) => update({ type: e.target.value })}><option value="">Tümü</option>{Object.entries(anomalyTypeLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
        <label>Önem<select value={filters.severity} onChange={(e) => update({ severity: e.target.value })}><option value="">Tümü</option><option value="CRITICAL">Kritik</option><option value="WARNING">Uyarı</option></select></label>
        <label>İnceleme<select value={filters.reviewed} onChange={(e) => update({ reviewed: e.target.value })}><option value="UNREVIEWED">İncelenmemiş</option><option value="REVIEWED">İncelenmiş</option><option value="ALL">Tümü</option></select></label>
        <label>Başlangıç<input type="date" value={filters.from} onChange={(e) => update({ from: e.target.value })} /></label>
        <label>Bitiş<input type="date" value={filters.to} onChange={(e) => update({ to: e.target.value })} /></label>
      </form>
      {!data ? <AdminLoadState {...state} /> : <>
        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>Tarih</th><th>Önem</th><th>Tür</th><th>SKU / ürün</th><th>Önce</th><th>Sonra</th><th>Değişim</th><th>Kaynak</th><th>Durum</th></tr></thead>
            <tbody>
              {data.items.map((row) => (
                <tr key={row.id}>
                  <td>{date(row.createdAt)}</td>
                  <td><span className={`health-pill ${row.severity === "CRITICAL" ? "critical" : "warning"}`}>{severityLabels[row.severity]}</span></td>
                  <td>{anomalyTypeLabels[row.type]}{detailText(row) && <small> {detailText(row)}</small>}</td>
                  <td><strong>{row.productName ?? "—"}</strong><small>{row.skuCode}</small></td>
                  <td>{valueText(row, row.oldValue)}</td><td>{valueText(row, row.newValue)}</td>
                  <td>{row.changePercent === null ? "—" : `%${num.format(row.changePercent)}`}</td>
                  <td>{anomalySourceLabels[row.source]}</td>
                  <td>{row.reviewedAt
                    ? <>İncelendi · {date(row.reviewedAt)}{row.reviewedByName && <small> {row.reviewedByName}</small>}{row.reviewNote && <small> Not: {row.reviewNote}</small>}</>
                    : canReview ? <ReviewForm row={row} onDone={state.reload} /> : "İncelenmedi"}</td>
                </tr>
              ))}
              {data.items.length === 0 && <tr><td colSpan={9}>Bu filtrelerde uyarı yok.</td></tr>}
            </tbody>
          </table>
        </div>
        <div className="ops-pagination">
          <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>Önceki</button>
          <span>Sayfa {page + 1} · {data.total} kayıt</span>
          <button type="button" disabled={(page + 1) * data.size >= data.total} onClick={() => setPage(page + 1)}>Sonraki</button>
        </div>
      </>}
    </section>
  );
}
