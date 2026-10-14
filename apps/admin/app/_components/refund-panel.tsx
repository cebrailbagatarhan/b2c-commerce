"use client";

import { useState, type FormEvent } from "react";
import { adminMutation } from "../../lib/admin-client";
import { type RefundView, type ReturnRefundContext } from "../../lib/refunds";
import { useAdminData } from "./admin-data";
import { money } from "./admin-format";
import { RefundHistory } from "./refund-history";

/** "Para iadesi" panel of the return detail page: computed breakdown, request, history. */
export function RefundPanel({ returnKey }: { returnKey: string }) {
  const [includeShipping, setIncludeShipping] = useState(false);
  const path = `returns/${encodeURIComponent(returnKey)}/refund?includeShipping=${includeShipping}`;
  const { data, ...state } = useAdminData<ReturnRefundContext>(path);
  const [note, setNote] = useState("");
  const [requestKey, setRequestKey] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [result, setResult] = useState<RefundView | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (busy || !data) return;
    // One key per intent: a retried click replays the same refund instead of creating another.
    const key = requestKey || crypto.randomUUID();
    setRequestKey(key);
    setBusy(true);
    setError("");
    try {
      const created = await adminMutation<RefundView>(`returns/${encodeURIComponent(returnKey)}/refund`, {
        idempotencyKey: key, includeShipping, note,
      });
      setResult(created);
      setRequestKey("");
      setNote("");
      state.reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "İade talebi gönderilemedi.");
    } finally {
      setBusy(false);
    }
  }

  const heading = <h2 id="refund-heading">Para iadesi</h2>;
  if (!data) {
    return (
      <section className="admin-section" aria-labelledby="refund-heading" aria-busy={state.loading}>
        {heading}
        {state.loading ? <p role="status">Para iadesi bilgisi yükleniyor…</p> : (
          <>
            <p className="admin-alert" role="alert">{state.error || "Para iadesi bilgisi yüklenemedi."}</p>
            <button type="button" className="table-action" onClick={state.reload}>Tekrar dene</button>
          </>
        )}
      </section>
    );
  }
  const canRequest = data.eligible && data.providerEnabled && data.total > 0 && !data.exceedsCap;
  return (
    <section className="admin-section" aria-labelledby="refund-heading" id="refund-panel">
      {heading}
      {!data.providerEnabled && <p className="admin-note" id="refund-provider-note">İade ödemesi sağlayıcısı henüz bağlı değil; para iadesi başlatılamaz. Aşağıdaki tutarlar yalnız hesaplamadır.</p>}
      {data.message && <p className="admin-note">{data.message}</p>}
      <p className="admin-note">Tahsil edilen {money(data.capturedAmount)} · daha önce iade/işlemde {money(data.refundedAmount)} · kalan iade limiti {money(data.remainingCap)}</p>
      <div className="table-wrap" tabIndex={0}>
        <table aria-label="İade edilebilir tutar dökümü">
          <thead><tr><th>Ürün</th><th>Ödenen satır tutarı</th><th>İade talebi</th><th>Daha önce iade</th><th>İade edilecek adet</th><th>İade tutarı</th></tr></thead>
          <tbody>
            {data.lines.map((line) => (
              <tr key={line.lineNo}>
                <td>{line.productName}<br /><small>{line.skuCode}</small></td>
                <td>{money(line.lineGross)} <small>({line.orderedQuantity} adet)</small></td>
                <td>{line.returnQuantity}</td>
                <td>{line.refundedQuantity}</td>
                <td>{line.remainingQuantity}</td>
                <td>{money(line.refundableAmount)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="admin-note">Satır tutarı, kupon/indirim payı düşülmüş ödenen tutardır; kısmi iade adet oranıyla hesaplanır, son adet kuruş farkını alır.</p>
      <form className="ops-form" onSubmit={(event) => void submit(event)} onChange={() => setRequestKey("")}>
        <label>
          <span><input type="checkbox" checked={includeShipping} disabled={busy || data.shippingGross <= 0 || data.shippingRefunded} onChange={(event) => setIncludeShipping(event.target.checked)} /> Kargo ücretini de iade et ({money(data.shippingGross)}){data.shippingRefunded && " — daha önce iade edildi"}</span>
        </label>
        <label>İç not (müşteri kişisel bilgisi yazmayın)<textarea value={note} maxLength={500} disabled={busy} onChange={(event) => setNote(event.target.value)} /></label>
        <p><strong>Toplam: {money(data.total)}</strong> <small>(ürün {money(data.merchandiseTotal)} + kargo {money(data.shippingTotal)})</small></p>
        {data.exceedsCap && <p className="admin-alert" role="alert">Toplam, kalan iade limitini aşıyor.</p>}
        {data.requiresApproval && <p className="admin-note">Bu tutar {money(data.approvalThreshold)} üzerinde: ikinci bir yetkilinin onayı gerekir (ADMIN veya MANAGEMENT, talebi açan kişi hariç).</p>}
        {error && <p className="admin-alert" role="alert">{error}</p>}
        {result && <p className="admin-note" role="status">Talep kaydedildi: {result.status === "PENDING_APPROVAL" ? "onay bekliyor." : result.status === "SUCCEEDED" ? "iade edildi." : "işleniyor."}</p>}
        <button className="primary-action" disabled={busy || !canRequest} aria-describedby={data.providerEnabled ? undefined : "refund-provider-note"}>Para iadesini talep et</button>
      </form>
      <h3>İade ödemesi geçmişi</h3>
      <RefundHistory refunds={data.refunds} onChanged={state.reload} />
    </section>
  );
}
