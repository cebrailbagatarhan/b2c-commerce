"use client";

import { brand } from "@29harf/ui/brand";
import { FormEvent, useState } from "react";
import { Button } from "@29harf/ui";
import { accountMutation } from "@/lib/account-client";

export function PasswordResetClient({ token }: { token: string }) {
  const [password, setPassword] = useState("");
  const [repeat, setRepeat] = useState("");
  const [message, setMessage] = useState(token ? "" : "Parola yenileme bağlantısı eksik.");
  const [done, setDone] = useState(false);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!token) return;
    if (password !== repeat) {
      setMessage("Parolalar eşleşmiyor.");
      return;
    }

    setBusy(true);
    setMessage("");
    try {
      await accountMutation("password/reset/confirm", "POST", {
        token,
        newPassword: password,
      });
      setDone(true);
      setMessage("Parolan yenilendi. Yeni parolanla giriş yapabilirsin.");
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Parola yenilenemedi.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="account-section account-link-result">
      <span>{brand.name} hesabı</span>
      <h1>Parola yenile</h1>
      {message && <p className="account-message" role="status">{message}</p>}
      {!done && token && (
        <form className="account-link-form" onSubmit={submit}>
          <label>
            <span>Yeni parola</span>
            <input type="password" minLength={10} value={password} onChange={(event) => setPassword(event.target.value)} required />
          </label>
          <label>
            <span>Yeni parola tekrar</span>
            <input type="password" minLength={10} value={repeat} onChange={(event) => setRepeat(event.target.value)} required />
          </label>
          <Button type="submit" disabled={busy}>{busy ? "Kaydediliyor…" : "Yeni parolayı kaydet"}</Button>
        </form>
      )}
      {done && <a className="h29-button h29-button--primary h29-button--md" href="/hesap/giris">Giriş yap</a>}
    </section>
  );
}
