"use client";

import { brand } from "@29harf/ui/brand";
import { FormEvent, useState } from "react";
import { Button } from "@29harf/ui";
import { accountMutation, type PublicAccount } from "@/lib/account-client";

type RegisterResult = {
  accepted: boolean;
  testVerificationToken?: string | null;
};

type ResetResult = {
  accepted: boolean;
  testResetToken?: string | null;
};

type VerificationResendResult = {
  accepted: boolean;
  testVerificationToken?: string | null;
};

export function AccountAccess({ nextHref = null }: { nextHref?: string | null }) {
  const [mode, setMode] = useState<"login" | "register" | "reset">("login");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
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
        setMessage("Doğrulama bağlantısı e-postana gönderildi. E-postandaki bağlantıyı açtıktan sonra giriş yapabilirsin. Bu adresle daha önce hesap açtıysan e-postanda nasıl devam edeceğin yazıyor.");
        return;
      }

      const requested = await accountMutation<ResetResult>("password/reset/request", "POST", { email });
      if (requested?.testResetToken) {
        setResetToken(requested.testResetToken);
        setMessage("Preview reset token üretildi. Yeni parolayı girip sıfırlamayı tamamlayabilirsin.");
      } else {
        setMessage("Hesabın varsa parola yenileme bağlantısını e-posta adresine gönderdik.");
      }
    } catch (error) {
      const text = error instanceof Error ? error.message : "İşlem başarısız.";
      setMessage(
        text === "Email verification is required."
          ? "E-posta doğrulaması gerekli. Doğrulama bağlantısını yeniden gönderebilirsin."
          : text
      );
    } finally {
      setBusy(false);
    }
  }

  async function resendVerification() {
    if (!email) {
      setMessage("Önce e-posta adresini gir.");
      return;
    }
    setBusy(true);
    setMessage("");
    try {
      const resent = await accountMutation<VerificationResendResult>(
        "verification/resend",
        "POST",
        { email },
      );
      if (resent?.testVerificationToken) {
        await accountMutation<PublicAccount>("verify-email", "POST", {
          token: resent.testVerificationToken,
        });
        setMessage("Test hesabı doğrulandı. Şimdi giriş yapabilirsin.");
      } else {
        setMessage("Hesabın doğrulanmamışsa yeni doğrulama bağlantısı e-posta adresine gönderildi.");
      }
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Doğrulama e-postası gönderilemedi.");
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
        <span>{brand.name} hesabı</span>
        <h1>Adreslerini ve favorilerini tek yerde tut.</h1>
        <p>Gerçek e-posta adresinle hesap oluşturabilirsin. Üyelik ve parola işlemlerinde tek kullanımlık doğrulama bağlantısı gönderilir.</p>
        <div className="account-security-note">
          <strong>Hesabın sana özel</strong>
          <span>Adreslerini yönet, favorilerini kaydet ve siparişlerini takip et.</span>
        </div>
      </div>

      <div className="account-access__panel">
        <div className="account-tabs" role="group" aria-label="Hesap işlemleri">
          <button type="button" aria-pressed={mode === "login"} onClick={() => { setMode("login"); setMessage(""); setResetToken(""); setPassword(""); }}>Giriş</button>
          <button type="button" aria-pressed={mode === "register"} onClick={() => { setMode("register"); setMessage(""); setResetToken(""); setPassword(""); }}>Üye ol</button>
          <button type="button" aria-pressed={mode === "reset"} onClick={() => { setMode("reset"); setMessage(""); setResetToken(""); setPassword(""); }}>Parola</button>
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
        {mode === "login" && message.includes("E-posta doğrulaması") && (
          <Button type="button" variant="secondary" onClick={resendVerification} disabled={busy}>
            Doğrulama e-postasını yeniden gönder
          </Button>
        )}
      </div>
    </section>
  );
}
