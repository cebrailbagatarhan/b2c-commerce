"use client";

import { useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date, money } from "./admin-format";
import { useStaff } from "./admin-shell";

type Item = {
  orderKey: string; orderStatus: string; grandTotal: number; currency: string;
  attemptKey: string; attemptStatus: string; provider: string;
  jobId: number | null; reason: string; jobStatus: string | null; jobAttempts: number;
  lastError: string | null; openedAt: string; resolvedAt: string | null;
};
type ListPage = { items: Item[]; page: number; size: number; hasNext: boolean };
type Detail = {
  order: { orderKey: string; status: string; currency: string; grandTotal: number; reservationExpiresAt: string; paidAt: string | null; createdAt: string };
  attempts: { attemptKey: string; attemptNo: number; provider: string; status: string; amount: number; currency: string; captureReference: string | null; failureCode: string | null; createdAt: string }[];
  jobs: { id: number; attemptKey: string; reason: string; status: string; attempts: number; lastError: string | null; createdAt: string; resolvedAt: string | null; resolutionNote: string | null }[];
  events: { provider: string; providerEventId: string; source: string; status: string; amount: number | null; currency: string | null; outcome: string | null; receivedAt: string; attemptKey: string | null }[];
};
type RetryResult = { providerStatus: string; outcome: string; orderStatus: string };

const reasonLabels: Record<string, string> = {
  LATE_PAYMENT_AFTER_RESERVATION_EXPIRY: "Rezervasyon süresi sonrası gelen ödeme",
  AMOUNT_OR_CURRENCY_MISMATCH: "Tutar / para birimi uyuşmazlığı",
  DUPLICATE_PROVIDER_CAPTURE: "Aynı deneme için ikinci tahsilat",
  PAYMENT_REVIEW_WITHOUT_JOB: "İncelemede, uzlaştırma kaydı yok",
  MANUAL_REVIEW: "Manuel inceleme",
};
const orderStatusLabels: Record<string, string> = {
  AWAITING_PAYMENT: "Ödeme bekleniyor", PAID: "Ödendi", EXPIRED: "Süresi doldu", CANCELLED: "İptal", PAYMENT_REVIEW: "Ödeme incelemede",
};
const jobStatusLabels: Record<string, string> = {
  PENDING: "Bekliyor", PROCESSING: "İşleniyor", RETRY: "Yeniden denenecek", DONE: "Çözüldü", DEAD: "Takılı kaldı",
};
const outcomeLabels: Record<string, string> = {
  CAPTURED: "Ödeme alındı", CAPTURE_REPLAY: "Tekrar bildirim (etkisiz)", LATE_CAPTURE_REVIEW: "Geç ödeme, incelemeye alındı",
  AMOUNT_MISMATCH_REVIEW: "Tutar uyuşmazlığı, incelemeye alındı", DUPLICATE_CAPTURE_REVIEW: "İkinci tahsilat, incelemeye alındı",
  FAILED: "Başarısız", CANCELLED: "İptal edildi", DUPLICATE: "Aynı olay daha önce işlendi",
  PROVIDER_PENDING: "Sağlayıcıda hâlâ bekliyor", PROVIDER_NOT_FOUND: "Sağlayıcıda kayıt bulunamadı",
  IGNORED_UNKNOWN_ATTEMPT: "Bilinmeyen deneme (yoksayıldı)", IGNORED_ALREADY_FINAL: "Deneme zaten sonuçlanmış",
};
const label = (map: Record<string, string>, key: string | null | undefined) => (key ? map[key] ?? key : "—");

export function PaymentReconciliationScreen() {
  const [state, setState] = useState<"open" | "resolved" | "all">("open");
  const [selected, setSelected] = useState<string | null>(null);
  // Held here: reloading the list swaps the whole screen for a loading state, which remounts the detail.
  const [notice, setNotice] = useState("");
  const { data, ...load } = useAdminData<ListPage>(`payments/reconciliation?state=${state}&size=50`);
  if (!data) return <AdminLoadState {...load} />;
  return <section className="admin-section">
    <div className="admin-section-heading"><div><span>Ödeme operasyonu</span><h1>Ödeme uzlaştırma</h1></div></div>
    <p className="admin-note">Geç gelen, tutarı uyuşmayan veya iki kez tahsil edilen ödemeler burada görünür. Sipariş bu ekrandan ödendi yapılmaz; yalnızca sağlayıcı durumu yeniden sorgulanır veya kayıt notla çözüldü işaretlenir.</p>
    <label className="invoice-filter">Durum
      <select value={state} onChange={(event) => { setSelected(null); setNotice(""); setState(event.target.value as typeof state); }}>
        <option value="open">Açık kayıtlar</option><option value="resolved">Çözülenler</option><option value="all">Tümü</option>
      </select>
    </label>
    <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Sipariş</th><th>Neden</th><th>Sipariş durumu</th><th>Tutar</th><th>Kayıt durumu</th><th>Açılış</th><th>İşlem</th></tr></thead><tbody>
      {data.items.map((row) => <tr key={`${row.orderKey}:${row.jobId ?? "x"}:${row.reason}`}>
        <td>{row.orderKey}<small>{row.attemptKey}</small></td>
        <td>{label(reasonLabels, row.reason)}{row.lastError && <small>{row.lastError}</small>}</td>
        <td>{label(orderStatusLabels, row.orderStatus)}</td>
        <td>{money(row.grandTotal)}</td>
        <td>{label(jobStatusLabels, row.jobStatus)}{row.jobAttempts > 0 && <small>{row.jobAttempts} deneme</small>}</td>
        <td>{date(row.openedAt)}</td>
        <td><button type="button" className="table-action" onClick={() => { setNotice(""); setSelected(selected === row.orderKey ? null : row.orderKey); }}>{selected === row.orderKey ? "Kapat" : "Ayrıntı"}</button></td>
      </tr>)}
      {data.items.length === 0 && <tr><td colSpan={7}>Bu durumda uzlaştırma kaydı bulunmuyor.</td></tr>}
    </tbody></table></div>
    {selected && <ReconciliationDetail key={selected} orderKey={selected} onChanged={load.reload} message={notice} onMessage={setNotice} />}
  </section>;
}

function ReconciliationDetail({ orderKey, onChanged, message, onMessage: setMessage }: { orderKey: string; onChanged: () => void; message: string; onMessage: (message: string) => void }) {
  const staff = useStaff();
  const canAct = staff.roles.includes("ADMIN") || staff.roles.includes("MANAGEMENT");
  const base = `payments/reconciliation/${encodeURIComponent(orderKey)}`;
  const { data, ...load } = useAdminData<Detail>(base);
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function run(action: () => Promise<void>, fallback: string) {
    if (busy) return;
    setBusy(true); setMessage(""); setError("");
    try { await action(); load.reload(); onChanged(); }
    catch (reason) { setError(reason instanceof Error ? reason.message : fallback); }
    finally { setBusy(false); }
  }

  function retry() {
    void run(async () => {
      const result = await adminMutation<RetryResult>(`${base}/retry`, {});
      setMessage(`Sağlayıcı durumu: ${result.providerStatus}. Sonuç: ${label(outcomeLabels, result.outcome)}. Sipariş: ${label(orderStatusLabels, result.orderStatus)}.`);
    }, "Sağlayıcı yeniden sorgulanamadı.");
  }

  function resolve(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (note.trim().length < 5) { setError("Çözüm notu en az 5 karakter olmalıdır."); return; }
    void run(async () => {
      await adminMutation(`${base}/resolve`, { note: note.trim() });
      setNote("");
      setMessage("Kayıt çözüldü olarak işaretlendi.");
    }, "Kayıt çözülemedi.");
  }

  if (!data) return <AdminLoadState {...load} />;
  const hasOpenJob = data.jobs.some((job) => job.status !== "DONE") || data.order.status === "PAYMENT_REVIEW";
  return <section className="admin-section" aria-label={`${orderKey} uzlaştırma ayrıntısı`}>
    <h2>{data.order.orderKey}</h2>
    <p className="admin-note">Sipariş durumu: <strong>{label(orderStatusLabels, data.order.status)}</strong> · Tutar: {money(data.order.grandTotal)} · Oluşturulma: {date(data.order.createdAt)}</p>
    {message && <p className="admin-note" role="status">{message}</p>}
    {error && <p className="admin-alert" role="alert">{error}</p>}

    <h3>Ödeme denemeleri</h3>
    <div className="table-wrap" tabIndex={0}><table><thead><tr><th>No</th><th>Sağlayıcı</th><th>Durum</th><th>Tutar</th><th>Tahsilat referansı</th><th>Hata</th><th>Oluşturulma</th></tr></thead><tbody>
      {data.attempts.map((a) => <tr key={a.attemptKey}><td>{a.attemptNo}</td><td>{a.provider}</td><td>{a.status}</td><td>{money(a.amount)}</td><td>{a.captureReference ?? "—"}</td><td>{a.failureCode ?? "—"}</td><td>{date(a.createdAt)}</td></tr>)}
    </tbody></table></div>

    <h3>Sağlayıcı olayları</h3>
    <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Zaman</th><th>Kaynak</th><th>Olay</th><th>Durum</th><th>Tutar</th><th>Sonuç</th></tr></thead><tbody>
      {data.events.map((e) => <tr key={`${e.provider}:${e.providerEventId}`}><td>{date(e.receivedAt)}</td><td>{e.source === "ADMIN_REQUERY" ? "Yeniden sorgu" : "Webhook"}</td><td>{e.providerEventId}</td><td>{e.status}</td><td>{e.amount === null ? "—" : `${money(e.amount)}${e.currency && e.currency !== "TRY" ? ` (${e.currency})` : ""}`}</td><td>{label(outcomeLabels, e.outcome)}</td></tr>)}
      {data.events.length === 0 && <tr><td colSpan={6}>Henüz sağlayıcı olayı yok.</td></tr>}
    </tbody></table></div>

    <h3>Uzlaştırma kayıtları</h3>
    <div className="table-wrap" tabIndex={0}><table><thead><tr><th>Neden</th><th>Durum</th><th>Deneme</th><th>Son not</th><th>Çözüm notu</th></tr></thead><tbody>
      {data.jobs.map((job) => <tr key={job.id}><td>{label(reasonLabels, job.reason)}</td><td>{label(jobStatusLabels, job.status)}</td><td>{job.attempts}</td><td>{job.lastError ?? "—"}</td><td>{job.resolutionNote ?? "—"}{job.resolvedAt && <small>{date(job.resolvedAt)}</small>}</td></tr>)}
      {data.jobs.length === 0 && <tr><td colSpan={5}>Uzlaştırma kaydı yok.</td></tr>}
    </tbody></table></div>

    {canAct ? hasOpenJob && <>
      <div className="admin-actions"><button type="button" className="table-action" disabled={busy} onClick={retry}>{busy ? "Çalışıyor…" : "Yeniden dene"}</button></div>
      <form onSubmit={resolve}>
        <label>Çözüm notu (zorunlu)
          <textarea value={note} onChange={(event) => setNote(event.target.value)} rows={3} maxLength={1000} required placeholder="Örn. Müşteriye iade yapıldı, dekont no: …" />
        </label>
        <button type="submit" className="primary-action" disabled={busy}>Çözüldü olarak işaretle</button>
      </form>
    </> : <p className="admin-note">Bu ekranda yalnızca görüntüleme yetkiniz var.</p>}
  </section>;
}
