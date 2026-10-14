"use client";

import Link from "next/link";
import { useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date, money } from "./admin-format";
import { useStaff } from "./admin-shell";
import {
  exportFlowNote,
  exportStatusLabels,
  type OrderExportActionResult,
  type OrderExportItem,
  type OrderExportPage,
} from "./order-export-types";

const filterOptions = ["PENDING", "FAILED", "DEAD", "IN_PROGRESS", "EXPORTED"] as const;

export function OrderExportScreen() {
  const [status, setStatus] = useState<string>("");
  const [search, setSearch] = useState("");
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState<string | null>(null);
  const [notice, setNotice] = useState("");
  const path = `order-exports?size=50${status ? `&status=${status}` : ""}${query ? `&q=${encodeURIComponent(query)}` : ""}`;
  const { data, ...load } = useAdminData<OrderExportPage>(path);
  if (!data) return <AdminLoadState {...load} />;
  const selectedItem = data.items.find((item) => item.orderKey === selected) ?? null;
  return <section className="admin-section">
    <div className="admin-section-heading"><div><span>ERP entegrasyonu</span><h1>ERP sipariş aktarımı</h1></div></div>
    <p className="admin-note">{exportFlowNote}</p>
    {!data.gatewayEnabled && <p className="admin-alert" role="status">ERP bağlantısı yapılandırılmadı. Aktarım işleri sırada bekler; hiçbir sipariş aktarılmış gösterilmez.</p>}
    {notice && <p className="admin-note" role="status">{notice}</p>}
    <p className="admin-note" aria-label="Durum özeti">
      {filterOptions.map((key) => `${exportStatusLabels[key]}: ${data.counts[key] ?? 0}`).join(" · ")}
    </p>
    <form className="invoice-filter" onSubmit={(event) => { event.preventDefault(); setSelected(null); setQuery(search.trim()); }}>
      <label>Aktarım durumu
        <select value={status} onChange={(event) => { setSelected(null); setStatus(event.target.value); }}>
          <option value="">Tümü</option>
          {filterOptions.map((key) => <option key={key} value={key}>{exportStatusLabels[key]}</option>)}
        </select>
      </label>
      <label>Sipariş veya belge no
        <input value={search} maxLength={64} onChange={(event) => setSearch(event.target.value)} />
      </label>
      <button type="submit" className="table-action">Ara</button>
    </form>
    <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Sipariş</th><th>Tutar</th><th>Aktarım durumu</th><th>Deneme</th><th>ERP belge no</th><th>Son hata</th><th>Oluşturulma</th><th>İşlem</th></tr></thead><tbody>
      {data.items.map((row) => <tr key={row.id}>
        <td><Link href={`/siparisler/${encodeURIComponent(row.orderKey)}`}>{row.orderKey}</Link></td>
        <td>{money(row.grandTotal)}</td>
        <td>{exportStatusLabels[row.status] ?? row.status}{row.exportMethod === "MANUAL" && <small>Elle aktarıldı</small>}{row.outcomeUnknown && <small>Sonuç belirsiz; önce ERP sorgulanır</small>}</td>
        <td>{row.attempts}{row.nextAttemptAt && (row.status === "FAILED" || row.status === "PENDING") && <small>Sonraki: {date(row.nextAttemptAt)}</small>}</td>
        <td>{row.erpDocumentRef ?? "—"}</td>
        <td>{row.lastError ?? "—"}</td>
        <td>{date(row.createdAt)}</td>
        <td><button type="button" className="table-action" onClick={() => setSelected(selected === row.orderKey ? null : row.orderKey)}>{selected === row.orderKey ? "Kapat" : "Ayrıntı"}</button></td>
      </tr>)}
      {data.items.length === 0 && <tr><td colSpan={8}>Bu süzgece uyan aktarım kaydı yok.</td></tr>}
    </tbody></table></div>
    {selectedItem && <ExportActions key={selectedItem.orderKey} item={selectedItem} onChanged={(text) => { setNotice(text); load.reload(); }} />}
  </section>;
}

function ExportActions({ item, onChanged }: { item: OrderExportItem; onChanged: (message: string) => void }) {
  const staff = useStaff();
  const canAct = staff.roles.includes("ADMIN") || staff.roles.includes("MANAGEMENT");
  const base = `order-exports/${encodeURIComponent(item.orderKey)}`;
  const [reference, setReference] = useState("");
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const open = item.status !== "EXPORTED" && item.status !== "IN_PROGRESS";

  async function run(action: () => Promise<string>, fallback: string) {
    if (busy) return;
    setBusy(true); setError("");
    try { onChanged(await action()); }
    catch (reason) { setError(reason instanceof Error ? reason.message : fallback); }
    finally { setBusy(false); }
  }

  function retry() {
    void run(async () => {
      const result = await adminMutation<OrderExportActionResult>(`${base}/retry`, {});
      return result.changed ? "İş yeniden sıraya alındı." : "İş zaten sırada, çalışıyor veya aktarılmış; değişiklik yapılmadı.";
    }, "Yeniden deneme başlatılamadı.");
  }

  function markManual(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!reference.trim()) { setError("ERP belge referansı zorunludur."); return; }
    if (note.trim().length < 5) { setError("Not en az 5 karakter olmalıdır."); return; }
    void run(async () => {
      await adminMutation<OrderExportActionResult>(`${base}/manual`, { erpReference: reference.trim(), note: note.trim() });
      setReference(""); setNote("");
      return "Sipariş elle aktarıldı olarak işaretlendi ve denetim kaydına yazıldı.";
    }, "Elle aktarım kaydedilemedi.");
  }

  return <section className="admin-section" aria-label={`${item.orderKey} aktarım işlemleri`}>
    <h2>{item.orderKey}</h2>
    <p className="admin-note">Dış anahtar: <strong>{item.externalKey}</strong> · Durum: {exportStatusLabels[item.status] ?? item.status} · Deneme: {item.attempts}</p>
    {item.manualNote && <p className="admin-note">Elle aktarım notu: {item.manualNote}</p>}
    {error && <p className="admin-alert" role="alert">{error}</p>}
    {!canAct ? <p className="admin-note">Bu ekranda yalnızca görüntüleme yetkiniz var.</p> : open ? <>
      <div className="admin-actions"><button type="button" className="table-action" disabled={busy} onClick={retry}>{busy ? "Çalışıyor…" : "Aktarımı yeniden dene"}</button></div>
      <p className="admin-note">Yalnızca olağanüstü durumda: sipariş ERP'ye elle girildiyse belge numarasıyla işaretleyin. Bu işlem denetim kaydına yazılır.</p>
      <form onSubmit={markManual}>
        <label>ERP belge referansı
          <input value={reference} maxLength={200} onChange={(event) => setReference(event.target.value)} required />
        </label>
        <label>Elle aktarım notu (zorunlu)
          <textarea value={note} onChange={(event) => setNote(event.target.value)} rows={3} maxLength={1000} required placeholder="Örn. Netsis'e elle girildi, fiş no kayıtta." />
        </label>
        <button type="submit" className="primary-action" disabled={busy}>Elle aktarıldı olarak işaretle</button>
      </form>
    </> : <p className="admin-note">{item.status === "EXPORTED" ? "Bu sipariş aktarıldı; işlem gerekmiyor." : "Aktarım şu anda işleniyor."}</p>}
  </section>;
}
