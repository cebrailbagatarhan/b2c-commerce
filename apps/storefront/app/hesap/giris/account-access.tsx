"use client";

import { FormEvent, useState } from "react";
import { Button } from "@29harf/ui";
import { accountMutation, type PublicAccount } from "@/lib/account-client";

type RegisterResult = {
  account: PublicAccount;
  testVerificationToken?: string | null;
};

type ResetResult = {
  accepted: boolean;
  testResetToken?: string | null;
};

export function AccountAccess({ nextHref = null }: { nextHref?: string | null }) {
  const [mode, setMode] = useState<"login" | "register" | "reset">("login");
  const [email, setEmail] = useState("demo@example.test");
  const [password, setPassword] = useState("DemoPassword-123");
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const [resetToken, setResetToken] = useState("");

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setMessage("");
    try {
      if (mode === "login") {
        await accountMutation<PublicAccount>("login", "POST", { email, password });
        window.location.href = nextHref ?? "/hesabim";
        return;
      }

      if (mode === "register") {
        const registered = await accountMutation<RegisterResult>("register", "POST", { email, password });
        if (registered?.testVerificationToken) {
          await accountMutation<PublicAccount>("verify-email", "POST", {
            token: registered.testVerificationToken,
          });
          await accountMutation<PublicAccount>("login", "POST", { email, password });
          window.location.href = nextHref ?? "/hesabim?new=1";
          return;
        }
        setMessage("Hesap oluşturuldu. E-posta doğrulama bağlantısı bekleniyor.");
        return;
      }

      const requested = await accountMutation<ResetResult>("password/reset/request", "POST", { email });
      if (requested?.testResetToken) {
        setResetToken(requested.testResetToken);
        setMessage("Preview reset token üretildi. Yeni parolayı girip sıfırlamayı tamamlayabilirsin.");
      } else {
        setMessage("Hesap varsa parola sıfırlama isteği oluşturuldu.");
      }
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "İşlem başarısız.");
    } finally {
      setBusy(false);
    }
  }

  async function confirmReset() {
    if (!resetToken) return;
    setBusy(true);
    try {
      await accountMutation("password/reset/confirm", "POST", {
        token: resetToken,
        newPassword: password,
      });
      setMessage("Parola yenilendi. Yeni parolanla giriş yapabilirsin.");
      setResetToken("");
      setMode("login");
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Sıfırlama başarısız.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="account-access">
      <div className="account-access__intro">
        <span>29 Harf hesabı</span>
        <h1>Adreslerini ve favorilerini tek yerde tut.</h1>
        <p>Bu canlı önizleme yalnız <strong>@example.test</strong> adreslerini kabul eder; gerçek e-posta veya kişisel veri girme.</p>
        <div className="account-security-note">
          <strong>Güvenlik modeli</strong>
          <span>HttpOnly session cookie · CSRF koruması · BCrypt · rate limit · nesne sahipliği</span>
        </div>
      </div>

      <div className="account-access__panel">
        <div className="account-tabs" role="tablist" aria-label="Hesap işlemleri">
          <button type="button" aria-selected={mode === "login"} onClick={() => setMode("login")}>Giriş</button>
          <button type="button" aria-selected={mode === "register"} onClick={() => setMode("register")}>Üye ol</button>
          <button type="button" aria-selected={mode === "reset"} onClick={() => setMode("reset")}>Parola</button>
        </div>

        <form onSubmit={submit}>
          <label>
            <span>E-posta</span>
            <input type="email" value={email} onChange={(event) => setEmail(event.target.value)} autoComplete="email" required />
          </label>
          {mode !== "reset" && (
            <label>
              <span>Parola</span>
              <input type="password" value={password} onChange={(event) => setPassword(event.target.value)} autoComplete={mode === "login" ? "current-password" : "new-password"} minLength={10} required />
            </label>
          )}
          {mode === "reset" && resetToken && (
            <label>
              <span>Yeni parola</span>
              <input type="password" value={password} onChange={(event) => setPassword(event.target.value)} minLength={10} required />
            </label>
          )}

          {mode === "reset" && resetToken ? (
            <Button type="button" onClick={confirmReset} disabled={busy}>Yeni parolayı kaydet</Button>
          ) : (
            <Button type="submit" disabled={busy}>
              {busy ? "İşleniyor…" : mode === "login" ? "Giriş yap" : mode === "register" ? "Hesap oluştur" : "Sıfırlama iste"}
            </Button>
          )}
        </form>

        {message && <p className="account-message" role="status">{message}</p>}
      </div>
    </section>
  );
}
