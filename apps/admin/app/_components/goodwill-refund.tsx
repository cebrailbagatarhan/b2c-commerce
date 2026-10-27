"use client";

import { useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { goodwillReasons, type OrderRefunds, type RefundView } from "../../lib/refunds";
import { useAdminData } from "./admin-data";
import { money } from "./admin-format";
import { RefundHistory } from "./refund-history";

/** Order-level refund history and goodwill refund. Fetches nothing until the section is opened. */
export function GoodwillRefund({ orderKey }: { orderKey: string }) {
  const [open, setOpen] = useState(false);
  return (
    <section className="admin-section" aria-labelledby="order-refunds-heading">
      <h2 id="order-refunds-heading">Para iadesi</h2>
      {open ? <GoodwillBody orderKey={orderKey} /> : (
        <button type="button" className="table-action" style={{ whiteSpace: "normal", maxWidth: "100%", textAlign: "left" }} onClick={() => setOpen(true)}>İade ödemelerini ve iyi niyet iadesini göster</button>
      )}
    </section>
  );
}

function GoodwillBody({ orderKey }: { orderKey: string }) {
  const { data, ...state } = useAdminData<OrderRefunds>(`orders/${encodeURIComponent(orderKey)}/refunds`);
  const [amount, setAmount] = useState("");
  const [reasonCode, setReasonCode] = useState("SERVICE_RECOVERY");
  const [reason, setReason] = useState("");
  const [requestKey, setRequestKey] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [message, setMessage] = useState("");

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy) return;
    const key = requestKey || crypto.randomUUID();
    setRequestKey(key);
    setBusy(true);
    setError("");
    setMessage("");
    try {
      await adminMutation<RefundView>(`orders/${encodeURIComponent(orderKey)}/goodwill-refund`, {
        idempotencyKey: key, amount: Number(amount.replace(",", ".")), reasonCode, reason,
      });
      setRequestKey("");
      setAmount("");
      setReason("");
      setMessage("İyi niyet iadesi talebi onaya gönderildi.");
      state.reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Talep gönderilemedi.");
    } finally {
      setBusy(false);
    }
  }

  if (!data) {
    return state.loading
      ? <p role="status">İade bilgisi yükleniyor…</p>
      : <><p className="admin-alert" role="alert">{state.error || "İade bilgisi yüklenemedi."}</p><button type="button" className="table-action" onClick={state.reload}>Tekrar dene</button></>;
  }
  return (
    <>
      <p className="admin-note">Tahsil edilen {money(data.capturedAmount)} · iade/işlemde {money(data.refundedAmount)} · kalan iade limiti {money(data.remainingCap)}</p>
      <RefundHistory refunds={data.refunds} onChanged={state.reload} />
      <h3>İyi niyet iadesi</h3>
      <p className="admin-note">Her iyi niyet iadesi, talebi açan kişi dışında bir ADMIN/MANAGEMENT onayı gerektirir. Müşteri kişisel bilgisi yazmayın.</p>
      {!data.providerEnabled && <p className="admin-note" id="goodwill-provider-note">İade ödemesi sağlayıcısı henüz bağlı değil; iyi niyet iadesi talep edilemez.</p>}
      <form className="ops-form" onSubmit={(event) => void submit(event)} onChange={() => setRequestKey("")}>
        <label>Tutar (TRY)<input inputMode="decimal" value={amount} required disabled={busy} onChange={(event) => setAmount(event.target.value)} /></label>
        <label>Neden<select value={reasonCode} disabled={busy} onChange={(event) => setReasonCode(event.target.value)}>{Object.entries(goodwillReasons).map(([value, label]) => <option key={value} value={value}>{label}</option>)}</select></label>
        <label>Açıklama<textarea value={reason} required minLength={3} maxLength={500} disabled={busy} onChange={(event) => setReason(event.target.value)} /></label>
        {error && <p className="admin-alert" role="alert">{error}</p>}
        {message && <p className="admin-note" role="status">{message}</p>}
        <button className="primary-action" disabled={busy || !data.providerEnabled || data.remainingCap <= 0 || !amount.trim() || reason.trim().length < 3}>İyi niyet iadesi talep et</button>
      </form>
    </>
  );
}
