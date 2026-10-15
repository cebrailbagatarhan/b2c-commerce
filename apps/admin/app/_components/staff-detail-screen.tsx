"use client";

import Link from "next/link";
import { useState, type FormEvent } from "react";
import { adminMutation, adminRequest, type StaffMember, type StaffResetResult, type StaffRole } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";
import { useStaff } from "./admin-shell";
import { STAFF_ROLES, statusLabel } from "./staff-labels";

export function StaffDetailScreen({ staffId }: { staffId: string }) {
  const { data, reload, ...state } = useAdminData<StaffMember>(`staff/${encodeURIComponent(staffId)}`);
  const [updated, setUpdated] = useState<StaffMember | null>(null);
  const member = updated && updated.id === data?.id ? updated : data;
  if (!member) return <AdminLoadState {...state} reload={reload} />;
  // Keyed by id only: mutations update `updated` in place so local state (temporary password, messages) survives.
  return <StaffEditor key={member.id} member={member} onUpdated={setUpdated} />;
}

function StaffEditor({ member, onUpdated }: { member: StaffMember; onUpdated: (member: StaffMember) => void }) {
  const me = useStaff();
  const self = me.id === member.id;
  const [roles, setRoles] = useState<StaffRole[]>(member.roles);
  const [displayName, setDisplayName] = useState(member.displayName ?? "");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [temporary, setTemporary] = useState("");

  async function run(action: () => Promise<void>, fallback: string) {
    setBusy(true);
    setMessage("");
    try { await action(); } catch (error) { setMessage(error instanceof Error ? error.message : fallback); } finally { setBusy(false); }
  }

  function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (roles.length === 0) { setMessage("En az bir rol seçin."); return; }
    void run(async () => {
      const saved = await adminRequest<StaffMember>(`staff/${member.id}`, "PATCH", { displayName, roles, version: member.version });
      onUpdated(saved);
      setRoles(saved.roles);
      setMessage(saved.pendingApprovalKey
        ? "ADMIN rolü verme talebi ikinci bir yetkilinin onayına gönderildi (Onay bekleyenler). Rol onaya kadar değişmez."
        : "Değişiklikler kaydedildi.");
    }, "Kaydedilemedi.");
  }

  const toggleStatus = () => void run(async () => {
    const wasActive = member.status === "ACTIVE";
    const changed = await adminMutation<StaffMember>(`staff/${member.id}/${wasActive ? "deactivate" : "reactivate"}`);
    onUpdated(changed);
    setMessage(wasActive ? "Hesap devre dışı bırakıldı; açık oturumlar sonlandırıldı." : "Hesap yeniden etkinleştirildi.");
  }, "Durum değiştirilemedi.");

  const reset = () => {
    if (!window.confirm("Geçici parola oluşturulsun mu? Mevcut oturumlar sonlandırılır.")) return;
    void run(async () => {
      const result = await adminMutation<StaffResetResult>(`staff/${member.id}/reset-password`);
      onUpdated(result.staff);
      if (result.temporaryPassword) setTemporary(result.temporaryPassword);
      else setMessage("Parola sıfırlama talebi ikinci bir yetkilinin onayına gönderildi (Onay bekleyenler). Parola onaya kadar değişmez.");
    }, "Parola sıfırlanamadı.");
  };

  const resetTwoFactor = () => {
    if (!window.confirm("İki adımlı doğrulama kaldırılsın mı? Kişinin tüm oturumları sonlandırılır. Cihazını kaybettiğini doğruladığınızdan emin olun.")) return;
    void run(async () => {
      const changed = await adminMutation<StaffMember>(`staff/${member.id}/reset-2fa`);
      onUpdated(changed);
      setMessage(changed.pendingApprovalKey
        ? "2FA sıfırlama talebi ikinci bir yetkilinin onayına gönderildi (Onay bekleyenler). Doğrulama onaya kadar açık kalır."
        : "İki adımlı doğrulama sıfırlandı; kişinin oturumları sonlandırıldı.");
    }, "2FA sıfırlanamadı.");
  };

  return (
    <section className="admin-section">
      <div className="admin-section-heading">
        <div><span>Personel</span><h1>{member.displayName || member.email}</h1></div>
        <Link className="table-action" href="/personel">Listeye dön</Link>
      </div>
      {message && <div className="admin-alert" role="status">{message}</div>}
      {temporary && (
        <div className="admin-alert" role="alert">
          <strong>Geçici parola (yalnızca şimdi gösterilir):</strong> <code>{temporary}</code>
          <p>Bu parolayı güvenli bir kanalla iletin. Kişi ilk girişte değiştirmek zorundadır.</p>
          <button type="button" className="table-action" onClick={() => void navigator.clipboard?.writeText(temporary).then(() => setMessage("Geçici parola panoya kopyalandı."), () => setMessage("Kopyalanamadı; parolayı elle seçin."))}>Kopyala</button>{" "}
          <button type="button" className="table-action" onClick={() => setTemporary("")}>Gizle</button>
        </div>
      )}
      <div className="table-wrap" tabIndex={0}>
        <table>
          <tbody>
            <tr><th>E-posta</th><td>{member.email}</td></tr>
            <tr><th>Durum</th><td>{statusLabel(member.status)}</td></tr>
            <tr><th>Parola değişimi</th><td>{member.mustChangePassword ? "Bekliyor" : "Gerekmiyor"}</td></tr>
            <tr><th>İki adımlı doğrulama</th><td>{member.twoFactorEnabled ? "Açık" : member.twoFactorRequired ? "Kurulmadı (rol için zorunlu)" : "Kapalı"}</td></tr>
            <tr><th>Oluşturulma</th><td>{date(member.createdAt)}</td></tr>
            <tr><th>Güncellenme</th><td>{date(member.updatedAt)}</td></tr>
          </tbody>
        </table>
      </div>

      <form className="admin-form" onSubmit={save}>
        <label>Ad soyad<input value={displayName} maxLength={120} onChange={(e) => setDisplayName(e.target.value)} /></label>
        <fieldset>
          <legend>Roller</legend>
          {STAFF_ROLES.map((role) => (
            <label key={role.value}>
              <input
                type="checkbox"
                checked={roles.includes(role.value)}
                disabled={self && role.value === "ADMIN"}
                onChange={() => setRoles((c) => c.includes(role.value) ? c.filter((r) => r !== role.value) : [...c, role.value])}
              /> {role.label}
            </label>
          ))}
          {self && <small>Kendi ADMIN rolünüzü kaldıramazsınız.</small>}
        </fieldset>
        <button className="primary-action" type="submit" disabled={busy}>Kaydet</button>
      </form>

      <div className="admin-form">
        <div className="admin-form__heading"><strong>Hesap işlemleri</strong></div>
        {self ? <small>Kendi hesabınızı burada devre dışı bırakamaz veya parolasını sıfırlayamazsınız.</small> : (
          <div>
            <button type="button" className="table-action" disabled={busy} onClick={toggleStatus}>
              {member.status === "ACTIVE" ? "Hesabı devre dışı bırak" : "Hesabı etkinleştir"}
            </button>{" "}
            <button type="button" className="table-action" disabled={busy} onClick={reset}>Parolayı sıfırla</button>{" "}
            {member.twoFactorEnabled && (
              <button type="button" className="table-action table-action--wrap" disabled={busy} onClick={resetTwoFactor}>İki adımlı doğrulamayı sıfırla</button>
            )}
          </div>
        )}
      </div>
    </section>
  );
}
