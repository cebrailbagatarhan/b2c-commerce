"use client";

import Link from "next/link";
import { useState } from "react";
import "../health.css";
import { adminMutation } from "../../lib/admin-client";
import { deadKindLabels, healthLabels, type RequeueResult, type SystemHealthReport } from "../../lib/health-types";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";
import { useStaff } from "./admin-shell";

export function SystemHealthScreen() {
  const staff = useStaff();
  const isAdmin = staff.roles.includes("ADMIN");
  const { data: report, ...state } = useAdminData<SystemHealthReport>("system-health");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");

  async function requeue(kind: string, id: number) {
    setBusy(true);
    setMessage("");
    try {
      const result = await adminMutation<RequeueResult>(`system-health/${kind}/${id}/requeue`);
      setMessage(result.requeued ? "Kayıt yeniden kuyruğa alındı." : `Kayıt zaten ${result.status} durumunda; değişiklik yapılmadı.`);
      state.reload();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Kayıt yeniden kuyruğa alınamadı.");
    } finally { setBusy(false); }
  }

  if (!report) return <AdminLoadState {...state} />;
  return (
    <>
      {message && <div className="admin-alert" role="status">{message}</div>}
      <section className="admin-section" id="admin-system-health">
        <div className="admin-section-heading">
          <div><span>Operasyon</span><h1>Sistem durumu</h1></div>
          <span className={`health-pill ${report.overall}`}>{healthLabels[report.overall]}</span>
          <button className="table-action" type="button" onClick={state.reload}>Yenile</button>
        </div>
        <p className="admin-note">Son hesaplama: {date(report.computedAt)}. Eşikler sunucu ortam değişkenleriyle ayarlanır; kişisel veri gösterilmez.</p>
        <div className="health-grid">
          {report.checks.map((check) => (
            <article key={check.key} className={check.status}>
              <h3>{check.title}</h3>
              <span className={`health-pill ${check.status}`}>{healthLabels[check.status]}</span>
              <p>{check.message}</p>
              <Link href={check.href} prefetch={false}>Ayrıntı →</Link>
            </article>
          ))}
        </div>
      </section>
      <section className="admin-section">
        <div className="admin-section-heading"><div><span>Başarısız kayıtlar</span><h2>Yeniden kuyruğa alınabilir (DEAD)</h2></div></div>
        <p className="admin-note">
          E-posta bildirimleri için <Link href="/bildirimler" prefetch={false}>Bildirimler</Link> sayfasını kullanın.
          {!isAdmin && " Yeniden kuyruğa alma yalnız yöneticiler içindir."}
        </p>
        <div className="table-wrap" tabIndex={0}>
          <table>
            <thead><tr><th>Tür</th><th>Kayıt</th><th>Deneme</th><th>Son hata</th><th>Zaman</th><th></th></tr></thead>
            <tbody>
              {report.deadItems.map((item) => (
                <tr key={`${item.kind}-${item.id}`}>
                  <td>{deadKindLabels[item.kind]}</td>
                  <td>#{item.id} · {item.label}</td>
                  <td>{item.attempts}</td>
                  <td>{item.lastError ?? "—"}</td>
                  <td>{date(item.at)}</td>
                  <td>{isAdmin && (
                    <button className="table-action" type="button" disabled={busy} onClick={() => void requeue(item.kind, item.id)}>
                      Yeniden kuyruğa al
                    </button>
                  )}</td>
                </tr>
              ))}
              {report.deadItems.length === 0 && <tr><td colSpan={6}>Başarısız kayıt yok.</td></tr>}
            </tbody>
          </table>
        </div>
      </section>
    </>
  );
}
