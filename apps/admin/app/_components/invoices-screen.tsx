"use client";

import { useState, type FormEvent } from "react";
import { adminMutation, type InvoiceOverview } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date, money } from "./admin-format";
import { InvoiceCreditDocuments } from "./invoice-credit-documents";
import { useStaff } from "./admin-shell";

const labels: Record<string, string> = { WAITING_PROVIDER: "Entegratör bekleniyor", NEEDS_INFORMATION: "Bilgi eksik", NOT_PREPARED: "Hazırlık bekliyor" };
const documentLabels: Record<string, string> = {
  PENDING: "Sırada", IN_PROGRESS: "Düzenleniyor", ISSUED: "Düzenlendi", REJECTED: "Reddedildi",
  FAILED: "Hata, yeniden denenecek", DEAD: "Başarısız (DEAD)", CANCELLED: "İptal edildi",
};
type Row = InvoiceOverview["items"][number];

export function InvoicesScreen() {
  const { data, ...state } = useAdminData<InvoiceOverview>("invoices?limit=200");
  const staff = useStaff();
  const isAdmin = staff.roles.includes("ADMIN");
  const [filter, setFilter] = useState("ALL");
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [correcting, setCorrecting] = useState<string | null>(null);
  async function act(orderKey: string, action: "prepare" | "issue" | "retry", fallback: string, done?: string) {
    if (busy) return;
    setBusy(`${action}:${orderKey}`); setError(""); setNotice("");
    try { await adminMutation(`invoices/${encodeURIComponent(orderKey)}/${action}`, {}); if (done) setNotice(done); state.reload(); }
    catch (e) { setError(e instanceof Error ? e.message : fallback); }
    finally { setBusy(null); }
  }
  if (!data) return <AdminLoadState {...state} />;
  const items = data.items.filter((row) => filter === "ALL" || row.status === filter);
  const correctingRow = data.items.find((row) => row.orderKey === correcting) ?? null;
  return <>
  <section className="admin-section">
    <div className="admin-section-heading"><div><span>E-fatura / e-arşiv</span><h1>Fatura hazırlığı</h1></div></div>
    <p className="admin-note" id="invoice-provider-note">{data.message}</p>
    <p className="admin-note">Son {data.items.length} ödenmiş sipariş (en fazla 200). Eski siparişlerin eksik fatura bilgileri güncel müşteri verisiyle otomatik doldurulmaz; yalnız yönetici gerekçeyle düzeltebilir.</p>
    <label className="invoice-filter">Hazırlık durumu<select value={filter} onChange={(e) => setFilter(e.target.value)}><option value="ALL">Tümü</option>{Object.entries(labels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
    {error && <p className="admin-alert" role="alert">{error}</p>}
    {notice && <p className="admin-note" role="status">{notice}</p>}
    <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Sipariş</th><th>Fatura türü / unvan</th><th>Tutar</th><th>Ödeme zamanı</th><th>Hazırlık durumu</th><th>Belge</th><th>İşlem</th></tr></thead><tbody>
      {items.map((row) => <tr key={row.orderKey}>
        <td>{row.orderKey}</td><td>{row.billingType === "BUSINESS" ? "Kurumsal" : row.billingType === "INDIVIDUAL" ? "Bireysel" : "Bilgi eksik"}{row.companyName && <small>{row.companyName}</small>}</td>
        <td>{money(row.grandTotal)}</td><td>{date(row.paidAt)}</td><td>{labels[row.status] ?? row.status}{row.preparedAt && <small>{date(row.preparedAt)}</small>}</td>
        <td><DocumentCell row={row} /></td>
        <td><div className="invoice-row-actions">
          {row.status === "NOT_PREPARED" && <button type="button" className="table-action" disabled={busy !== null} onClick={() => void act(row.orderKey, "prepare", "Hazırlık kaydı oluşturulamadı.")}>{busy === `prepare:${row.orderKey}` ? "Hazırlanıyor…" : "Hazırlık kaydı oluştur"}</button>}
          {row.status === "WAITING_PROVIDER" && !row.documentStatus && (data.issuanceEnabled
            ? <button type="button" className="table-action" disabled={busy !== null} onClick={() => void act(row.orderKey, "issue", "Fatura isteği oluşturulamadı.", `${row.orderKey} için fatura isteği kuyruğa alındı.`)}>{busy === `issue:${row.orderKey}` ? "Kuyruğa alınıyor…" : "Fatura kes"}</button>
            : <span>Bağlantı bekleniyor.</span>)}
          {row.documentStatus === "ISSUED" && <>
            <a className="table-action" href={`/api/admin/invoices/${encodeURIComponent(row.orderKey)}/document?format=pdf`} download>PDF indir</a>
            <a className="table-action" href={`/api/admin/invoices/${encodeURIComponent(row.orderKey)}/document?format=xml`} download>XML indir</a>
          </>}
          {data.issuanceEnabled && ["FAILED", "DEAD", "REJECTED"].includes(row.documentStatus ?? "") && <button type="button" className="table-action" disabled={busy !== null} onClick={() => void act(row.orderKey, "retry", "Yeniden deneme başlatılamadı.", `${row.orderKey} yeniden denenecek.`)}>{busy === `retry:${row.orderKey}` ? "Başlatılıyor…" : "Yeniden dene"}</button>}
          {isAdmin && row.status !== "NOT_PREPARED" && !["ISSUED", "IN_PROGRESS", "CANCELLED"].includes(row.documentStatus ?? "") && <button type="button" className="table-action" disabled={busy !== null} onClick={() => setCorrecting(correcting === row.orderKey ? null : row.orderKey)}>{correcting === row.orderKey ? "Düzeltmeyi kapat" : "Fatura bilgisini düzelt"}</button>}
          {row.status === "NEEDS_INFORMATION" && !isAdmin && <span>Bilgiler yönetici tarafından düzeltilmeli.</span>}
        </div></td>
      </tr>)}
      {items.length === 0 && <tr><td colSpan={7}>Bu durumda sipariş bulunmuyor.</td></tr>}
    </tbody></table></div>
    {correctingRow && <CorrectionForm key={correctingRow.orderKey} row={correctingRow} onDone={(text) => { setCorrecting(null); setNotice(text); state.reload(); }} />}
  </section>
  <InvoiceCreditDocuments />
  </>;
}

function DocumentCell({ row }: { row: Row }) {
  if (!row.documentStatus) return <>—</>;
  return <>
    {documentLabels[row.documentStatus] ?? row.documentStatus}
    {row.documentNumber && <small>No: {row.documentNumber}</small>}
    {row.ettn && <small>ETTN: {row.ettn}</small>}
    {row.errorClass && row.documentStatus !== "ISSUED" && <small>Hata sınıfı: {row.errorClass}{row.errorCode ? ` (${row.errorCode})` : ""}</small>}
    {row.attempts != null && row.attempts > 0 && row.documentStatus !== "ISSUED" && <small>Deneme: {row.attempts}</small>}
    {row.issuedAt && <small>{date(row.issuedAt)}</small>}
  </>;
}

function CorrectionForm({ row, onDone }: { row: Row; onDone: (message: string) => void }) {
  const [type, setType] = useState(row.billingType === "BUSINESS" ? "BUSINESS" : "INDIVIDUAL");
  const [companyName, setCompanyName] = useState("");
  const [taxOffice, setTaxOffice] = useState("");
  const [taxId, setTaxId] = useState("");
  const [reason, setReason] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    setBusy(true); setError("");
    try {
      const result = await adminMutation<{ changed: boolean }>(`invoices/${encodeURIComponent(row.orderKey)}/billing-correction`, {
        type, reason: reason.trim(),
        companyName: type === "BUSINESS" ? companyName.trim() : null,
        taxOffice: type === "BUSINESS" ? taxOffice.trim() : null,
        taxId: taxId.trim() || null,
      });
      onDone(result.changed ? `${row.orderKey} fatura bilgisi düzeltildi ve denetim kaydına yazıldı.` : "Girilen bilgi mevcut bilgiyle aynı; değişiklik yapılmadı.");
    } catch (e) { setError(e instanceof Error ? e.message : "Fatura bilgisi düzeltilemedi."); }
    finally { setBusy(false); }
  }
  return <form className="invoice-correction" onSubmit={(event) => void submit(event)} aria-label={`${row.orderKey} fatura bilgisi düzeltme`}>
    <strong>{row.orderKey} · fatura bilgisi düzeltme</strong>
    <p className="admin-note">Yalnız fatura düzenlenmeden önce yapılabilir. Kim, ne zaman ve neden değiştirdi kaydedilir; kimlik/vergi numarası kayıtta maskelenir.</p>
    <label>Fatura türü<select value={type} onChange={(e) => setType(e.target.value)}><option value="INDIVIDUAL">Bireysel</option><option value="BUSINESS">Kurumsal</option></select></label>
    {type === "BUSINESS" && <>
      <label>Ticari unvan<input value={companyName} maxLength={200} required onChange={(e) => setCompanyName(e.target.value)} /></label>
      <label>Vergi dairesi<input value={taxOffice} maxLength={120} required onChange={(e) => setTaxOffice(e.target.value)} /></label>
    </>}
    <label>Vergi / T.C. kimlik numarası<input value={taxId} inputMode="numeric" maxLength={11} required={type === "BUSINESS"} onChange={(e) => setTaxId(e.target.value.replace(/\D/g, ""))} /></label>
    <label>Düzeltme gerekçesi<textarea value={reason} rows={3} minLength={10} maxLength={1000} required onChange={(e) => setReason(e.target.value)} /></label>
    {error && <p className="admin-alert" role="alert">{error}</p>}
    <button type="submit" className="table-action" disabled={busy}>{busy ? "Kaydediliyor…" : "Düzeltmeyi kaydet"}</button>
  </form>;
}
