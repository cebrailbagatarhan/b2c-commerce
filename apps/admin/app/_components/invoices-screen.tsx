"use client";

import { useState } from "react";
import { adminMutation, type InvoiceOverview } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date, money } from "./admin-format";

const labels: Record<string, string> = { WAITING_PROVIDER: "Entegratör bekleniyor", NEEDS_INFORMATION: "Bilgi eksik", NOT_PREPARED: "Hazırlık bekliyor" };

export function InvoicesScreen() {
  const { data, ...state } = useAdminData<InvoiceOverview>("invoices?limit=200");
  const [filter, setFilter] = useState("ALL");
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState("");
  async function prepare(orderKey: string) {
    if (busy) return;
    setBusy(orderKey); setError("");
    try { await adminMutation(`invoices/${encodeURIComponent(orderKey)}/prepare`, {}); state.reload(); }
    catch (e) { setError(e instanceof Error ? e.message : "Hazırlık kaydı oluşturulamadı."); }
    finally { setBusy(null); }
  }
  if (!data) return <AdminLoadState {...state} />;
  const items = data.items.filter((row) => filter === "ALL" || row.status === filter);
  return <section className="admin-section">
    <div className="admin-section-heading"><div><span>E-fatura / e-arşiv</span><h1>Fatura hazırlığı</h1></div><button type="button" className="table-action" disabled aria-describedby="invoice-provider-note">Fatura kes</button></div>
    <p className="admin-note" id="invoice-provider-note">{data.message}</p>
    <p className="admin-note">Son {data.items.length} ödenmiş sipariş (en fazla 200). Eski siparişlerin eksik fatura bilgileri güncel müşteri verisiyle otomatik doldurulmaz.</p>
    <label className="invoice-filter">Hazırlık durumu<select value={filter} onChange={(e) => setFilter(e.target.value)}><option value="ALL">Tümü</option>{Object.entries(labels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
    {error && <p className="admin-alert" role="alert">{error}</p>}
    <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Sipariş</th><th>Fatura türü / unvan</th><th>Tutar</th><th>Ödeme zamanı</th><th>Hazırlık durumu</th><th>İşlem</th></tr></thead><tbody>
      {items.map((row) => <tr key={row.orderKey}>
        <td>{row.orderKey}</td><td>{row.billingType === "BUSINESS" ? "Kurumsal" : row.billingType === "INDIVIDUAL" ? "Bireysel" : "Bilgi eksik"}{row.companyName && <small>{row.companyName}</small>}</td>
        <td>{money(row.grandTotal)}</td><td>{date(row.paidAt)}</td><td>{labels[row.status] ?? row.status}{row.preparedAt && <small>{date(row.preparedAt)}</small>}</td>
        <td>{row.status === "NOT_PREPARED" ? <button type="button" className="table-action" disabled={busy !== null} onClick={() => void prepare(row.orderKey)}>{busy === row.orderKey ? "Hazırlanıyor…" : "Hazırlık kaydı oluştur"}</button> : row.status === "NEEDS_INFORMATION" ? "Bilgiler operasyon tarafından incelenmeli." : "Bağlantı bekleniyor."}</td>
      </tr>)}
      {items.length === 0 && <tr><td colSpan={6}>Bu durumda sipariş bulunmuyor.</td></tr>}
    </tbody></table></div>
  </section>;
}
