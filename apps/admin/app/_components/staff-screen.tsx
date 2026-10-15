"use client";

import Link from "next/link";
import { useState, type FormEvent } from "react";
import { adminMutation, type StaffMember, type StaffPage, type StaffRole } from "../../lib/admin-client";
import { AdminLoadState, useAdminData } from "./admin-data";
import { date } from "./admin-format";
import { STAFF_ROLES, roleLabel, statusLabel } from "./staff-labels";

export function StaffScreen() {
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const { data, reload, ...state } = useAdminData<StaffPage>(`staff?${query}&page=${page}&size=25`);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [roles, setRoles] = useState<StaffRole[]>(["SUPPORT"]);

  function filter(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    const params = new URLSearchParams();
    for (const key of ["q", "status", "role"]) {
      const value = String(form.get(key) || "");
      if (value) params.set(key, value);
    }
    setPage(0);
    setQuery(params.toString());
  }

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const formElement = event.currentTarget;
    const form = new FormData(formElement);
    setMessage("");
    if (roles.length === 0) { setMessage("En az bir rol seçin."); return; }
    const password = String(form.get("password") || "");
    if (password.length < 10 || password.length > 128) { setMessage("Parola 10-128 karakter olmalıdır."); return; }
    setBusy(true);
    try {
      const created = await adminMutation<StaffMember>("staff", {
        email: String(form.get("email") || ""),
        displayName: String(form.get("displayName") || ""),
        roles,
        password,
      });
      formElement.reset();
      setRoles(["SUPPORT"]);
      setMessage(`${created.email} oluşturuldu. İlk girişte parolasını değiştirmesi istenecek.`);
      reload();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Personel oluşturulamadı.");
    } finally { setBusy(false); }
  }

  function toggle(role: StaffRole) {
    setRoles((current) => current.includes(role) ? current.filter((r) => r !== role) : [...current, role]);
  }

  return (
    <section className="admin-section">
      <div className="admin-section-heading">
        <div><span>Erişim yönetimi</span><h1>Personel</h1></div>
        <small>{data?.total ?? "…"} hesap</small>
      </div>
      {message && <div className="admin-alert" role="status">{message}</div>}

      <form className="admin-form" onSubmit={create}>
        <div className="admin-form__heading"><div><strong>Yeni personel</strong><small>Geçici parola girin; kişi ilk girişte değiştirmek zorundadır.</small></div></div>
        <label>E-posta<input name="email" type="email" maxLength={320} required autoComplete="off" /></label>
        <label>Ad soyad<input name="displayName" maxLength={120} autoComplete="off" /></label>
        <label>Geçici parola (10-128 karakter)<input name="password" type="password" minLength={10} maxLength={128} required autoComplete="new-password" /></label>
        <fieldset>
          <legend>Roller</legend>
          {STAFF_ROLES.map((role) => (
            <label key={role.value}><input type="checkbox" checked={roles.includes(role.value)} onChange={() => toggle(role.value)} /> {role.label}</label>
          ))}
        </fieldset>
        <button className="primary-action" type="submit" disabled={busy}>{busy ? "Oluşturuluyor…" : "Personel oluştur"}</button>
      </form>

      <form className="ops-filters" onSubmit={filter}>
        <label>E-posta veya ad<input name="q" type="search" maxLength={120} /></label>
        <label>Durum<select name="status"><option value="">Tümü</option><option value="ACTIVE">Aktif</option><option value="DISABLED">Devre dışı</option></select></label>
        <label>Rol<select name="role"><option value="">Tümü</option>{STAFF_ROLES.map((r) => <option key={r.value} value={r.value}>{r.label}</option>)}</select></label>
        <button className="primary-action" type="submit">Filtrele</button>
      </form>

      {!data ? <AdminLoadState {...state} reload={reload} /> : (
        <>
          <div className="table-wrap" tabIndex={0}>
            <table>
              <thead><tr><th>E-posta</th><th>Ad</th><th>Roller</th><th>Durum</th><th>2FA</th><th>Oluşturulma</th><th></th></tr></thead>
              <tbody>
                {data.items.map((member) => (
                  <tr key={member.id}>
                    <td>{member.email}{member.mustChangePassword ? " (parola değişimi bekliyor)" : ""}</td>
                    <td>{member.displayName ?? "—"}</td>
                    <td>{member.roles.map(roleLabel).join(", ")}</td>
                    <td>{statusLabel(member.status)}</td>
                    <td>{member.twoFactorEnabled ? "Açık" : member.twoFactorRequired ? "Kurulmadı (zorunlu)" : "Kapalı"}</td>
                    <td>{date(member.createdAt)}</td>
                    <td><Link className="table-action" href={`/personel/${member.id}`}>Yönet</Link></td>
                  </tr>
                ))}
                {data.items.length === 0 && <tr><td colSpan={7}>Bu filtrelerle personel bulunamadı.</td></tr>}
              </tbody>
            </table>
          </div>
          <div className="ops-pagination">
            <button disabled={page === 0} onClick={() => setPage((p) => p - 1)}>Önceki</button>
            <span>Sayfa {page + 1} · {data.total} kayıt</span>
            <button disabled={(page + 1) * data.size >= data.total} onClick={() => setPage((p) => p + 1)}>Sonraki</button>
          </div>
        </>
      )}
    </section>
  );
}
