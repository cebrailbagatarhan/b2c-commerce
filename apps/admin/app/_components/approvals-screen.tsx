"use client";

import Link from "next/link";
import { useState } from "react";
import { adminMutation } from "../../lib/admin-client";
import {
  approvalStatusLabel, approvalTypeLabel, goodwillReasons,
  type Approval, type ApprovalDecision, type ApprovalPage,
} from "../../lib/refunds";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date, money } from "./admin-format";
import { useStaff } from "./admin-shell";

const FILTERS = [["PENDING", "Bekleyen"], ["APPROVED", "Onaylanan"], ["REJECTED", "Reddedilen"], ["EXPIRED", "Süresi dolan"]] as const;

function Details({ approval }: { approval: Approval }) {
  const p = approval.payload;
  if (approval.type === "REFUND") {
    const orderKey = String(p.orderKey ?? "");
    const returnKey = typeof p.returnKey === "string" ? p.returnKey : "";
    return (
      <>
        <div>{p.kind === "GOODWILL" ? "İyi niyet iadesi" : "İade talebi"} · {approval.amount != null && <strong>{money(approval.amount)}</strong>}</div>
        <div>Sipariş: <Link href={`/siparisler/${encodeURIComponent(orderKey)}`}>{orderKey}</Link></div>
        {returnKey && <div>İade: <Link href={`/iadeler/${encodeURIComponent(returnKey)}`}>{returnKey}</Link></div>}
        {typeof p.reasonCode === "string" && <div>Neden: {goodwillReasons[p.reasonCode] ?? p.reasonCode}</div>}
        <small>Ürün {money(Number(p.merchandiseAmount ?? 0))} + kargo {money(Number(p.shippingAmount ?? 0))}. Açıklama için siparişin iade geçmişine bakın.</small>
      </>
    );
  }
  if (approval.type === "STAFF_ROLE_ESCALATION") {
    return <div>Personel #{String(p.staffId)}: {(p.rolesBefore as string[] | undefined)?.join(", ")} → {(p.rolesAfter as string[] | undefined)?.join(", ")}</div>;
  }
  if (approval.type === "STAFF_TWO_FACTOR_RESET") {
    return <div>Personel #{String(p.staffId)} için iki adımlı doğrulama kaldırılacak ve oturumları kapatılacak.</div>;
  }
  return <div>Personel #{String(p.staffId)} için geçici parola oluşturulacak ve oturumları kapatılacak.</div>;
}

export function ApprovalsScreen() {
  const staff = useStaff();
  const [status, setStatus] = useState<string>("PENDING");
  const { data, ...state } = useAdminData<ApprovalPage>(`approvals?status=${status}`);
  const [busyKey, setBusyKey] = useState("");
  const [rejectFor, setRejectFor] = useState("");
  const [note, setNote] = useState("");
  const [error, setError] = useState("");
  const [oneTime, setOneTime] = useState("");

  async function decide(approval: Approval, action: "approve" | "reject") {
    if (busyKey) return;
    if (action === "reject" && note.trim().length < 3) { setError("Ret için açıklama yazın."); return; }
    setBusyKey(approval.approvalKey);
    setError("");
    try {
      const result = await adminMutation<ApprovalDecision>(`approvals/${encodeURIComponent(approval.approvalKey)}/${action}`, {
        version: approval.version, note: action === "reject" ? note : "",
      });
      const temporary = result.result?.temporaryPassword;
      if (typeof temporary === "string") setOneTime(temporary);
      setRejectFor("");
      setNote("");
      state.reload();
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "İşlem başarısız.");
      state.reload();
    } finally {
      setBusyKey("");
    }
  }

  return (
    <section className="admin-section" aria-labelledby="approvals-heading">
      <div className="admin-section-heading"><div><span>Dört göz ilkesi</span><h1 id="approvals-heading">Onay bekleyenler</h1></div></div>
      <p className="admin-note">Yüksek tutarlı iadeler, tüm iyi niyet iadeleri ve (açıksa) personel parola sıfırlama / ADMIN rolü verme işlemleri ikinci bir yetkilinin onayını bekler. Talebi açan kişi kendi talebini onaylayamaz. Süresi dolan talepler uygulanmaz.</p>
      <div className="ops-filters" role="group" aria-label="Durum süzgeci">
        {FILTERS.map(([value, label]) => (
          <button key={value} type="button" className="table-action" aria-pressed={status === value} onClick={() => { setStatus(value); setRejectFor(""); }}>{label}</button>
        ))}
      </div>
      {error && <p className="admin-alert" role="alert">{error}</p>}
      {oneTime && (
        <div className="admin-alert" role="alert">
          <strong>Geçici parola (yalnızca şimdi gösterilir):</strong> <code>{oneTime}</code>
          <p>Parolayı güvenli bir kanalla ilgili personele iletin; ilk girişte değiştirmek zorundadır.</p>
          <button type="button" className="table-action" onClick={() => setOneTime("")}>Gizle</button>
        </div>
      )}
      {!data ? <AdminLoadState {...state} /> : (
        <>
          {!data.items.length && <p>{status === "PENDING" ? "Onay bekleyen talep yok." : "Kayıt yok."}</p>}
          {data.items.length > 0 && (
            <div className="table-wrap" tabIndex={0}>
              <table aria-label="Onay talepleri">
                <thead><tr><th>Tür</th><th>Ayrıntı</th><th>Talep eden</th><th>Tarih</th><th>Durum</th><th>İşlem</th></tr></thead>
                <tbody>
                  {data.items.map((approval) => {
                    const own = approval.requestedByStaffId === staff.id;
                    const pending = approval.status === "PENDING";
                    const busy = busyKey === approval.approvalKey;
                    return (
                      <tr key={approval.approvalKey}>
                        <td>{approvalTypeLabel[approval.type] ?? approval.type}</td>
                        <td><Details approval={approval} /></td>
                        <td>{approval.requestedByEmail ?? "—"}</td>
                        <td>{date(approval.requestedAt)}<br /><small>Son: {date(approval.expiresAt)}</small></td>
                        <td>
                          {approvalStatusLabel[approval.status]}
                          {approval.decidedByEmail && <><br /><small>{approval.decidedByEmail}</small></>}
                          {approval.decisionNote && <><br /><small>{approval.decisionNote}</small></>}
                        </td>
                        <td>
                          {pending && (
                            <>
                              <button type="button" className="table-action" disabled={busy || own} aria-describedby={own ? `own-${approval.approvalKey}` : undefined} onClick={() => void decide(approval, "approve")}>Onayla</button>{" "}
                              <button type="button" className="table-action" disabled={busy} onClick={() => { setRejectFor(rejectFor === approval.approvalKey ? "" : approval.approvalKey); setError(""); }}>Reddet</button>
                              {own && <small id={`own-${approval.approvalKey}`}><br />Kendi talebinizi onaylayamazsınız.</small>}
                              {rejectFor === approval.approvalKey && (
                                <div className="ops-form">
                                  <label>Ret açıklaması (zorunlu)<textarea value={note} maxLength={1000} onChange={(event) => setNote(event.target.value)} /></label>
                                  <button type="button" className="primary-action" disabled={busy} onClick={() => void decide(approval, "reject")}>Reddi kaydet</button>
                                </div>
                              )}
                            </>
                          )}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
          <p className="admin-note">{data.total} kayıt.</p>
        </>
      )}
    </section>
  );
}
