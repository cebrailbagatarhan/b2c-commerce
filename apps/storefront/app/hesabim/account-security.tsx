"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { Button, Dialog } from "@29harf/ui";
import styles from "./account-security.module.css";
import {
  accountGet,
  accountMutation,
  type AccountSession,
  type PublicAccount,
} from "@/lib/account-client";

type Notice = { kind: "ok" | "error"; text: string } | null;
type EmailChangeState = { pending: boolean; newEmailMasked?: string; expiresAt?: string };

function phoneDigits(value: string | null) {
  let digits = (value ?? "").replace(/\D/g, "");
  if (digits.startsWith("90") && digits.length >= 12) digits = digits.slice(2);
  if (digits.startsWith("0")) digits = digits.slice(1);
  return digits.slice(0, 10);
}

function errorText(error: unknown, fallback: string) {
  const status = (error as { status?: number }).status;
  if (status === 429) return "Çok fazla deneme yapıldı. Lütfen biraz sonra tekrar dene.";
  return error instanceof Error && error.message ? error.message : fallback;
}

function Status({ notice }: { notice: Notice }) {
  if (!notice) return null;
  return (
    <p
      className={`${styles.status} ${notice.kind === "error" ? styles.statusError : ""}`}
      role={notice.kind === "error" ? "alert" : "status"}
    >
      {notice.text}
    </p>
  );
}

export function AccountSecurity({
  account,
  onAccountChange,
}: {
  account: PublicAccount;
  onAccountChange: (account: PublicAccount) => void;
}) {
  const [passwordForm, setPasswordForm] = useState({ current: "", next: "", repeat: "" });
  const [passwordNotice, setPasswordNotice] = useState<Notice>(null);
  const [profileName, setProfileName] = useState(account.fullName ?? "");
  const [profilePhone, setProfilePhone] = useState(phoneDigits(account.phone));
  const [profileNotice, setProfileNotice] = useState<Notice>(null);
  const [sessions, setSessions] = useState<AccountSession[]>([]);
  const [sessionNotice, setSessionNotice] = useState<Notice>(null);
  const [exportNotice, setExportNotice] = useState<Notice>(null);
  const [busy, setBusy] = useState(false);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deletePassword, setDeletePassword] = useState("");
  const [deleteNotice, setDeleteNotice] = useState<Notice>(null);
  const [emailChange, setEmailChange] = useState<EmailChangeState>({ pending: false });
  const [emailForm, setEmailForm] = useState({ address: "", secret: "" });
  const [emailChangeNotice, setEmailChangeNotice] = useState<Notice>(null);

  const dateFormat = new Intl.DateTimeFormat("tr-TR", { dateStyle: "medium", timeStyle: "short" });

  const loadSessions = useCallback(async () => {
    try {
      setSessions(await accountGet<AccountSession[]>("sessions"));
    } catch {
      setSessionNotice({ kind: "error", text: "Oturumlar yüklenemedi." });
    }
  }, []);

  useEffect(() => { void loadSessions(); }, [loadSessions]);

  const loadEmailChange = useCallback(async () => {
    try {
      setEmailChange(await accountGet<EmailChangeState>("email-change"));
    } catch {
      // The form still works without the pending-change summary.
    }
  }, []);

  useEffect(() => { void loadEmailChange(); }, [loadEmailChange]);

  async function requestEmailChange(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    try {
      await accountMutation("email-change", "POST", {
        currentPassword: emailForm.secret,
        newEmail: emailForm.address.trim(),
      });
      setEmailForm({ address: "", secret: "" });
      setEmailChangeNotice({
        kind: "ok",
        text: "İsteğin alındı. Adres uygunsa yeni adresine bir onay bağlantısı gönderdik; eski adresine de bilgi verdik. Onaylayana kadar giriş adresin değişmez.",
      });
      await loadEmailChange();
    } catch (error) {
      setEmailChangeNotice({ kind: "error", text: errorText(error, "Değişiklik isteği gönderilemedi.") });
    } finally {
      setBusy(false);
    }
  }

  async function cancelEmailChange() {
    setBusy(true);
    try {
      await accountMutation("email-change", "DELETE");
      setEmailChangeNotice({ kind: "ok", text: "Bekleyen değişiklik iptal edildi." });
      await loadEmailChange();
    } catch (error) {
      setEmailChangeNotice({ kind: "error", text: errorText(error, "Değişiklik iptal edilemedi.") });
    } finally {
      setBusy(false);
    }
  }

  async function changePassword(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (passwordForm.next.length < 10) {
      setPasswordNotice({ kind: "error", text: "Yeni parola en az 10 karakter olmalı." });
      return;
    }
    if (passwordForm.next !== passwordForm.repeat) {
      setPasswordNotice({ kind: "error", text: "Yeni parola alanları aynı değil." });
      return;
    }
    setBusy(true);
    try {
      await accountMutation("password/change", "POST", {
        currentPassword: passwordForm.current,
        newPassword: passwordForm.next,
      });
      setPasswordForm({ current: "", next: "", repeat: "" });
      setPasswordNotice({ kind: "ok", text: "Parolan değiştirildi. Diğer cihazlardaki oturumlar kapatıldı." });
      await loadSessions();
    } catch (error) {
      setPasswordNotice({ kind: "error", text: errorText(error, "Parola değiştirilemedi.") });
    } finally {
      setBusy(false);
    }
  }

  async function saveProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (profilePhone && !/^5\d{9}$/.test(profilePhone)) {
      setProfileNotice({ kind: "error", text: "Telefon +90 sonrası 10 hane olmalı ve 5 ile başlamalı." });
      return;
    }
    setBusy(true);
    try {
      const updated = await accountMutation<PublicAccount>("profile", "PUT", {
        fullName: profileName,
        phone: profilePhone ? `+90${profilePhone}` : "",
        version: account.version,
      });
      if (updated) onAccountChange(updated);
      setProfileNotice({ kind: "ok", text: "Profil bilgilerin kaydedildi." });
    } catch (error) {
      setProfileNotice({ kind: "error", text: errorText(error, "Profil kaydedilemedi.") });
    } finally {
      setBusy(false);
    }
  }

  async function revokeSession(session: AccountSession) {
    try {
      await accountMutation(`sessions/${session.id}`, "DELETE");
      if (session.current) {
        window.location.href = "/";
        return;
      }
      setSessionNotice({ kind: "ok", text: "Oturum kapatıldı." });
      await loadSessions();
    } catch (error) {
      setSessionNotice({ kind: "error", text: errorText(error, "Oturum kapatılamadı.") });
    }
  }

  async function revokeOthers() {
    try {
      const result = await accountMutation<{ revoked: number }>("sessions/revoke-others", "POST");
      setSessionNotice({ kind: "ok", text: `${result?.revoked ?? 0} diğer oturum kapatıldı.` });
      await loadSessions();
    } catch (error) {
      setSessionNotice({ kind: "error", text: errorText(error, "Oturumlar kapatılamadı.") });
    }
  }

  async function downloadData() {
    setBusy(true);
    setExportNotice(null);
    try {
      const response = await fetch("/api/account/data-export", { credentials: "include", cache: "no-store" });
      if (!response.ok) {
        throw Object.assign(new Error("Veriler indirilemedi."), { status: response.status });
      }
      const blob = await response.blob();
      const url = URL.createObjectURL(blob);
      const link = document.createElement("a");
      link.href = url;
      link.download = "29harf-verilerim.json";
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
      setExportNotice({ kind: "ok", text: "Verilerin indirildi." });
    } catch (error) {
      setExportNotice({ kind: "error", text: errorText(error, "Veriler indirilemedi.") });
    } finally {
      setBusy(false);
    }
  }

  async function deleteAccount(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    try {
      await accountMutation("delete", "POST", { password: deletePassword });
      // The server already expired the session cookie; leave the account area.
      window.location.href = "/";
    } catch (error) {
      setDeleteNotice({ kind: "error", text: errorText(error, "Hesap silinemedi.") });
      setBusy(false);
    }
  }

  return (
    <section className="account-section" id="hesap-guvenligi" aria-labelledby="hesap-guvenligi-baslik">
      <div className="account-section__heading">
        <div><span>Hesap güvenliği</span><h2 id="hesap-guvenligi-baslik">Güvenlik ve kişisel veriler</h2></div>
      </div>

      <div className={styles.grid}>
        <form className={`${styles.card} ${styles.form}`} onSubmit={changePassword}>
          <h3>Parolayı değiştir</h3>
          <label><span>Mevcut parola</span>
            <input type="password" autoComplete="current-password" required value={passwordForm.current}
              onChange={(e) => setPasswordForm((c) => ({ ...c, current: e.target.value }))} /></label>
          <label><span>Yeni parola (en az 10 karakter)</span>
            <input type="password" autoComplete="new-password" required minLength={10} maxLength={128} value={passwordForm.next}
              onChange={(e) => setPasswordForm((c) => ({ ...c, next: e.target.value }))} /></label>
          <label><span>Yeni parola (tekrar)</span>
            <input type="password" autoComplete="new-password" required minLength={10} maxLength={128} value={passwordForm.repeat}
              onChange={(e) => setPasswordForm((c) => ({ ...c, repeat: e.target.value }))} /></label>
          <Status notice={passwordNotice} />
          <Button type="submit" disabled={busy}>Parolayı değiştir</Button>
          <p>Bu cihazdaki oturumun açık kalır; diğer tüm cihazlardaki oturumların kapatılır.</p>
        </form>

        <form className={`${styles.card} ${styles.form}`} onSubmit={saveProfile}>
          <h3>Profil bilgileri</h3>
          <label><span>E-posta</span><input value={account.email} readOnly aria-describedby="eposta-notu" /></label>
          <p id="eposta-notu" className={styles.hint}>Giriş adresini aşağıdaki &quot;E-posta adresini değiştir&quot; bölümünden değiştirebilirsin.</p>
          <label><span>Profil adı soyadı</span>
            <input autoComplete="name" maxLength={180} value={profileName}
              onChange={(e) => setProfileName(e.target.value)} /></label>
          <label><span>Cep numarası (+90 sonrası 10 hane)</span>
            <input type="tel" inputMode="numeric" autoComplete="tel-national" placeholder="5XXXXXXXXX"
              pattern="5[0-9]{9}|" value={profilePhone}
              onChange={(e) => setProfilePhone(phoneDigits(e.target.value))} /></label>
          <Status notice={profileNotice} />
          <Button type="submit" disabled={busy}>Profili kaydet</Button>
        </form>

        <form className={`${styles.card} ${styles.form}`} onSubmit={requestEmailChange} aria-labelledby="adres-degistir-baslik">
          <h3 id="adres-degistir-baslik">E-posta adresini değiştir</h3>
          {emailChange.pending && (
            <p role="status">
              {emailChange.newEmailMasked} adresine değişiklik bekliyor
              {emailChange.expiresAt ? ` (${dateFormat.format(new Date(emailChange.expiresAt))} tarihine kadar geçerli)` : ""}.
              {" "}Yeni adresine gelen bağlantıyla onayla. Yeni bir istek göndermek bekleyeni geçersiz kılar.
            </p>
          )}
          <label><span>Yeni giriş adresin</span>
            <input type="email" autoComplete="off" required maxLength={320} value={emailForm.address}
              onChange={(e) => setEmailForm((c) => ({ ...c, address: e.target.value }))} /></label>
          <label><span>Onay için mevcut şifren</span>
            <input type="password" autoComplete="current-password" required maxLength={128} value={emailForm.secret}
              onChange={(e) => setEmailForm((c) => ({ ...c, secret: e.target.value }))} /></label>
          <Status notice={emailChangeNotice} />
          <div className={styles.actions}>
            <Button type="submit" disabled={busy}>Değişiklik iste</Button>
            {emailChange.pending && (
              <Button type="button" variant="secondary" onClick={cancelEmailChange} disabled={busy}>Bekleyeni iptal et</Button>
            )}
          </div>
          <p>Onay bağlantısı yeni adresine gider; eski adresine iptal bağlantılı bir uyarı gönderilir. Onayladığında diğer cihazlardaki oturumların kapatılır.</p>
        </form>

        <div className={`${styles.card} ${styles.wide}`}>
          <h3>Açık oturumlar</h3>
          <ul className={styles.sessions}>
            {sessions.map((session) => (
              <li key={session.id}>
                <div>
                  <strong>{session.device ?? "Bilinmeyen cihaz"}</strong>
                  {session.current && <span className={styles.badge}>Bu cihaz</span>}
                  <small>
                    Açılış: {dateFormat.format(new Date(session.createdAt))} · Son kullanım: {dateFormat.format(new Date(session.lastSeenAt))}
                  </small>
                </div>
                <Button variant="secondary" size="sm" onClick={() => revokeSession(session)}
                  aria-label={`${session.device ?? "Oturum"} oturumunu kapat`}>
                  {session.current ? "Çıkış yap" : "Oturumu kapat"}
                </Button>
              </li>
            ))}
            {sessions.length === 0 && <li>Oturum bulunamadı.</li>}
          </ul>
          <Status notice={sessionNotice} />
          <div className={styles.actions}>
            <Button variant="secondary" onClick={revokeOthers} disabled={sessions.filter((s) => !s.current).length === 0}>
              Diğer tüm cihazlardaki oturumları kapat
            </Button>
          </div>
        </div>

        <div className={styles.card}>
          <h3>Verilerimi indir</h3>
          <p>
            Hesabına ait kişisel verileri (profil, adresler, favoriler, sipariş özetleri, iade talepleri) JSON dosyası olarak indir.
            Parola ve oturum bilgileri dosyaya eklenmez.
          </p>
          <Status notice={exportNotice} />
          <div className={styles.actions}>
            <Button variant="secondary" onClick={downloadData} disabled={busy}>Verilerimi indir (JSON)</Button>
          </div>
        </div>

        <div className={`${styles.card} ${styles.danger}`}>
          <h3>Hesabımı sil</h3>
          <p>
            Hesabını ve kişisel verilerini kalıcı olarak silebilirsin. Bu işlem geri alınamaz.
          </p>
          <div className={styles.actions}>
            <button type="button" className={styles.dangerButton}
              onClick={() => { setDeleteNotice(null); setDeletePassword(""); setDeleteOpen(true); }}>
              Hesabımı sil…
            </button>
          </div>
        </div>
      </div>

      <Dialog
        open={deleteOpen}
        onClose={() => { if (!busy) setDeleteOpen(false); }}
        title="Hesabını silmek istediğine emin misin?"
        description="Bu işlem geri alınamaz."
      >
        <form className={styles.form} onSubmit={deleteAccount}>
          <p><strong>Silinecekler</strong></p>
          <ul className={styles.dialogList}>
            <li>Giriş bilgilerin, ad ve telefon bilgin; tüm açık oturumların</li>
            <li>Kayıtlı adreslerin, favorilerin, sepetin ve stok haberci kayıtların</li>
            <li>Bekleyen doğrulama ve parola yenileme bağlantıların</li>
          </ul>
          <p><strong>Yasal saklama nedeniyle korunacaklar</strong></p>
          <ul className={styles.dialogList}>
            <li>Verilmiş siparişlerin, fatura ve ödeme kayıtların; sipariş anındaki ürün, tutar ve teslimat/fatura adresi bilgileri değiştirilmeden saklanır</li>
          </ul>
          <p>
            Ödemesi bekleyen, teslim edilmemiş siparişin veya sonuçlanmamış iade talebin varsa hesap silinemez.
            Aynı e-posta ile daha sonra yeni bir hesap açabilirsin; eski siparişler yeni hesabına bağlanmaz.
          </p>
          <label><span>Onay için parolan</span>
            <input type="password" autoComplete="current-password" required value={deletePassword}
              onChange={(e) => setDeletePassword(e.target.value)} /></label>
          <Status notice={deleteNotice} />
          <div className={styles.actions}>
            <Button type="button" variant="secondary" onClick={() => setDeleteOpen(false)} disabled={busy}>Vazgeç</Button>
            <button type="submit" className={styles.dangerButton} disabled={busy || deletePassword.length === 0}>
              Hesabımı kalıcı olarak sil
            </button>
          </div>
        </form>
      </Dialog>
    </section>
  );
}
