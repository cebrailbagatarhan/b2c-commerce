"use client";

import { useState } from "react";
import { adminMutation, type NotificationRow } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";

export function NotificationsScreen() {
  const { data: notifications, ...state } = useAdminData<NotificationRow[]>("notifications?limit=100");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  async function retryNotification(id: number) {
    setBusy(true);
    setMessage("");
    try {
      await adminMutation<NotificationRow>(`notifications/${id}/retry`);
      state.reload();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Bildirim yeniden kuyruğa alınamadı.");
    } finally { setBusy(false); }
  }
  async function resolveUnknown(id: number, decision: "RESEND" | "MARK_SENT") {
    const text = decision === "RESEND"
      ? "Aynı e-posta müşteriye ikinci kez gidebilir. Yeniden gönderilsin mi?"
      : "Bu e-posta gönderildi olarak işaretlensin mi? Başka bir kontrol yapılmayacak.";
    if (!window.confirm(text)) return;
    setBusy(true);
    setMessage("");
    try {
      await adminMutation<NotificationRow>(`notifications/${id}/resolve-unknown`, { decision });
      state.reload();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Karar uygulanamadı.");
    } finally { setBusy(false); }
  }
  if (!notifications) return <AdminLoadState {...state} />;
  return (
    <>
    {message && <div className="admin-alert" role="alert">{message}</div>}
    <section className="admin-section" id="admin-notifications">
          <div className="admin-section-heading">
            <div><span>Bildirim kuyruğu</span><h1>E-posta teslimat durumu</h1></div>
            <small>Token/payload gösterilmez.</small>
          </div>
          <div className="table-wrap" tabIndex={0}>
            <table>
              <thead><tr><th>Şablon</th><th>Alıcı</th><th>Durum</th><th>Deneme</th><th>Gönderim</th><th>Hata</th><th></th></tr></thead>
              <tbody>
                {notifications.map((row) => (
                  <tr key={row.id}>
                    <td>{row.templateKey}</td>
                    <td>{row.recipientEmail}</td>
                    <td>{row.status === "UNKNOWN_DELIVERY" ? "TESLİMAT BELİRSİZ" : row.status}</td>
                    <td>{row.attempts}</td>
                    <td>{date(row.sentAt)}</td>
                    <td>{row.lastError ?? "—"}</td>
                    <td>{(row.status === "DEAD" || row.status === "RETRY") && (
                      <button className="table-action" type="button" disabled={busy} onClick={() => void retryNotification(row.id)}>
                        Yeniden dene
                      </button>
                    )}
                    {row.status === "UNKNOWN_DELIVERY" && (
                      <>
                        <button className="table-action" type="button" disabled={busy} onClick={() => void resolveUnknown(row.id, "MARK_SENT")}>
                          Gönderildi say
                        </button>
                        <button className="table-action" type="button" disabled={busy} onClick={() => void resolveUnknown(row.id, "RESEND")}>
                          Yeniden gönder
                        </button>
                      </>
                    )}</td>
                  </tr>
                ))}
                {notifications.length === 0 && <tr><td colSpan={7}>Bildirim kaydı yok.</td></tr>}
              </tbody>
            </table>
          </div>
        </section>
    </>
  );
}
