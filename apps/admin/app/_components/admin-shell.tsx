"use client";

import { BrandLogo } from "@29harf/ui";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { createContext, useContext, useEffect, useState, type FormEvent, type ReactNode } from "react";
import { adminGet, adminMutation, ADMIN_SESSION_EXPIRED, type Staff } from "../../lib/admin-client";
import { adminSections, canAccess, isActiveSection, type AdminSectionId } from "../../lib/admin-navigation";

const StaffContext = createContext<Staff | null>(null);
export function useStaff() {
  const staff = useContext(StaffContext);
  if (!staff) throw new Error("Staff context requires an authenticated admin shell.");
  return staff;
}

export function AdminAccess({ section, children }: { section: AdminSectionId; children: ReactNode }) {
  const staff = useStaff();
  if (!canAccess(staff, section)) return (
    <section className="admin-section admin-page-state">
      <h1>Bu sayfaya erişiminiz yok</h1>
      <p>Bu bölüm için farklı bir personel yetkisi gerekiyor.</p>
      <Link href="/" className="table-action">Özete dön</Link>
    </section>
  );
  return children;
}

function ForcedPasswordChange({ staff, onChanged, onLogout }: { staff: Staff; onChanged: () => void; onLogout: () => void }) {
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [again, setAgain] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setMessage("");
    if (next.length < 10 || next.length > 128) { setMessage("Yeni parola 10-128 karakter olmalıdır."); return; }
    if (next !== again) { setMessage("Yeni parola tekrarı eşleşmiyor."); return; }
    setBusy(true);
    try {
      await adminMutation<void>("auth/password", { currentPassword: current, newPassword: next });
      setCurrent(""); setNext(""); setAgain("");
      onChanged();
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Parola değiştirilemedi.");
    } finally { setBusy(false); }
  }
  return (
    <main className="admin-shell admin-login-shell">
      <section className="admin-login-card">
        <BrandLogo />
        <p className="eyebrow">29 HARF AVM · PERSONEL</p>
        <h1>Parolanızı değiştirin</h1>
        <p>{staff.email} hesabı geçici parola ile açıldı. Devam etmek için kendi parolanızı belirleyin.</p>
        {message && <div className="admin-alert" role="alert">{message}</div>}
        <form onSubmit={submit}>
          <label><span>Geçici / mevcut parola</span><input type="password" autoComplete="current-password" value={current} onChange={(e) => setCurrent(e.target.value)} required /></label>
          <label><span>Yeni parola (en az 10 karakter)</span><input type="password" autoComplete="new-password" minLength={10} maxLength={128} value={next} onChange={(e) => setNext(e.target.value)} required /></label>
          <label><span>Yeni parola (tekrar)</span><input type="password" autoComplete="new-password" minLength={10} maxLength={128} value={again} onChange={(e) => setAgain(e.target.value)} required /></label>
          <button type="submit" disabled={busy}>{busy ? "Kaydediliyor…" : "Parolayı değiştir"}</button>
        </form>
        <button type="button" className="table-action" onClick={onLogout} disabled={busy}>Çıkış</button>
      </section>
    </main>
  );
}

export function AdminShell({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  const [staff, setStaff] = useState<Staff | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [message, setMessage] = useState("");
  const [openMenuPath, setOpenMenuPath] = useState<string | null>(null);
  const menuOpen = openMenuPath === pathname;

  useEffect(() => {
    const controller = new AbortController();
    const expire = () => {
      setStaff(null);
      setPassword("");
      setOpenMenuPath(null);
    };
    window.addEventListener(ADMIN_SESSION_EXPIRED, expire);
    void adminGet<Staff>("auth/me", controller.signal)
      .then((current) => { if (!controller.signal.aborted) setStaff(current); })
      .catch((error: Error & { status?: number }) => {
        if (!controller.signal.aborted && error.status !== 401) setMessage(error.message);
      })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => {
      controller.abort();
      window.removeEventListener(ADMIN_SESSION_EXPIRED, expire);
    };
  }, []);

  async function login(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setMessage("");
    try {
      const current = await adminMutation<Staff>("auth/login", { email, password });
      setPassword("");
      setStaff(current);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Personel girişi başarısız.");
    } finally { setBusy(false); }
  }

  async function logout() {
    setBusy(true);
    setMessage("");
    try {
      await adminMutation<void>("auth/logout");
      setStaff(null);
      setOpenMenuPath(null);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Çıkış yapılamadı. Lütfen tekrar deneyin.");
    } finally { setBusy(false); }
  }

  if (loading) return <main className="admin-shell admin-loading" role="status">Oturum kontrol ediliyor…</main>;
  if (!staff) return (
    <main className="admin-shell admin-login-shell">
      <section className="admin-login-card">
        <BrandLogo />
        <p className="eyebrow">29 HARF AVM · PERSONEL</p>
        <h1>Operasyon merkezi</h1>
        <p>Devam etmek için personel hesabınızla giriş yapın.</p>
        {message && <div className="admin-alert" role="alert">{message}</div>}
        <form onSubmit={login}>
          <label><span>Personel e-posta</span><input type="email" autoComplete="username" value={email} onChange={(event) => setEmail(event.target.value)} required /></label>
          <label><span>Parola</span><input type="password" autoComplete="current-password" value={password} onChange={(event) => setPassword(event.target.value)} required /></label>
          <button type="submit" disabled={busy}>{busy ? "Giriş yapılıyor…" : "Personel girişi"}</button>
        </form>
        <small>Bu alan yetkili 29 Harf personeli içindir. Erişim için yöneticinizle görüşün.</small>
      </section>
    </main>
  );

  if (staff.mustChangePassword) return (
    <ForcedPasswordChange
      staff={staff}
      onChanged={() => { void adminGet<Staff>("auth/me").then(setStaff).catch(() => setStaff(null)); }}
      onLogout={() => void logout()}
    />
  );

  const visibleSections = adminSections.filter((item) => canAccess(staff, item.id));
  const active = adminSections.find((item) => isActiveSection(pathname, item.href));
  return (
    <StaffContext.Provider value={staff}>
      <div className="admin-shell">
        <a className="h29-skip-link" href="#admin-content">İçeriğe geç</a>
        <header className="admin-topbar">
          <div className="admin-identity">
            <BrandLogo compact />
            <div><p className="eyebrow">29 HARF AVM · YÖNETİM</p><strong title={staff.email}>{staff.email}</strong><small>{staff.roles.join(" · ")}</small></div>
          </div>
          <button type="button" onClick={() => void logout()} disabled={busy}>Çıkış</button>
        </header>
        {message && <div className="admin-alert" role="alert">{message}</div>}
        <div className="admin-workspace">
          <aside className="admin-sidebar">
            <button className="admin-menu-toggle" type="button" aria-expanded={menuOpen} aria-controls="admin-page-navigation" onClick={() => setOpenMenuPath(menuOpen ? null : pathname)}>
              <span>Menü · {active?.label ?? "Yönetim"}</span><span aria-hidden="true">{menuOpen ? "−" : "+"}</span>
            </button>
            <nav id="admin-page-navigation" className="admin-page-nav" data-open={menuOpen} aria-label="Yönetim bölümleri">
              <span className="admin-page-nav__label">Çalışma alanı</span>
              {visibleSections.map((item) => (
                <Link key={item.id} href={item.href} prefetch={false} aria-current={isActiveSection(pathname, item.href) ? "page" : undefined} onClick={() => setOpenMenuPath(null)}>
                  {item.label}<span aria-hidden="true">›</span>
                </Link>
              ))}
            </nav>
          </aside>
          <main id="admin-content" className="admin-content" tabIndex={-1}>{children}</main>
        </div>
      </div>
    </StaffContext.Provider>
  );
}
