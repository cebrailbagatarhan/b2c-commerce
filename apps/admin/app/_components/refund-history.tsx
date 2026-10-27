"use client";

import Link from "next/link";
import { useState } from "react";
import { adminMutation } from "../../lib/admin-client";
import { refundStatusLabel, type RefundView } from "../../lib/refunds";
import { date, money } from "./admin-format";
import { useStaff } from "./admin-shell";

/** Refund history table shared by the return panel and the order goodwill panel. */
export function RefundHistory({ refunds, onChanged }: { refunds: RefundView[]; onChanged: () => void }) {
  const staff = useStaff();
  const canRetry = staff.roles.some((role) => role === "ADMIN" || role === "MANAGEMENT");
  const [busyKey, setBusyKey] = useState("");
  const [error, setError] = useState("");

  async function retry(refundKey: string) {
    if (busyKey) return;
    setBusyKey(refundKey);
    setError("");
    try {
      await adminMutation(`refunds/${encodeURIComponent(refundKey)}/retry`);
      onChanged();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Yeniden denenemedi.");
    } finally {
      setBusyKey("");
    }
  }

  if (!refunds.length) return <p>Bu kayıt için para iadesi talebi yok.</p>;
  return (
    <>
      {error && <p className="admin-alert" role="alert">{error}</p>}
      <div className="table-wrap" tabIndex={0}>
        <table aria-label="Para iadesi geçmişi">
          <thead><tr><th>Tarih</th><th>Tür</th><th>Tutar</th><th>Durum</th><th>Talep eden</th><th>Ayrıntı</th></tr></thead>
          <tbody>
            {refunds.map((refund) => (
              <tr key={refund.refundKey}>
                <td>{date(refund.createdAt)}</td>
                <td>{refund.kind === "GOODWILL" ? "İyi niyet iadesi" : "İade talebi"}</td>
                <td>{money(refund.amount)}{refund.shippingAmount > 0 && <small> (kargo {money(refund.shippingAmount)})</small>}</td>
                <td>
                  <strong>{refundStatusLabel[refund.status] ?? refund.status}</strong>
                  {refund.status === "PENDING_APPROVAL" && <> · <Link href="/onaylar">Onay bekleyenler</Link></>}
                </td>
                <td>{refund.requestedBy ?? "—"}</td>
                <td>
                  {refund.lines.length > 0 && <ul>{refund.lines.map((line) => <li key={line.lineNo}>{line.productName} × {line.quantity} · {money(line.amount)}</li>)}</ul>}
                  {refund.failureCode && <p className="admin-note">Başarısız: {refund.failureCode}</p>}
                  {refund.needsAttention && <p className="admin-alert" role="alert">Elle inceleme gerekiyor: {refund.attentionReason}. Sağlayıcı kaydını kontrol edin; sistem bu iade için otomatik yeniden deneme yapmıyor.</p>}
                  {refund.status === "SUBMITTED" && !refund.needsAttention && <p className="admin-note">Sağlayıcıdan sonuç bekleniyor (deneme {refund.attempts}).</p>}
                  {canRetry && ["REQUESTED", "SUBMITTED"].includes(refund.status) && (
                    <button type="button" className="table-action" disabled={busyKey === refund.refundKey} onClick={() => void retry(refund.refundKey)}>Yeniden dene</button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
