"use client";

import { brand } from "@29harf/ui/brand";
import { useEffect, useState } from "react";
import { accountMutation, type PublicAccount } from "@/lib/account-client";

export function VerifyEmailClient({ token }: { token: string }) {
  const [status, setStatus] = useState<"loading" | "success" | "error">("loading");
  const [message, setMessage] = useState("E-posta doğrulanıyor…");

  useEffect(() => {
    if (!token) {
      setStatus("error");
      setMessage("Doğrulama bağlantısı eksik.");
      return;
    }

    let active = true;
    void accountMutation<PublicAccount>("verify-email", "POST", { token })
      .then(() => {
        if (!active) return;
        setStatus("success");
        setMessage("E-posta adresin doğrulandı. Artık giriş yapabilirsin.");
      })
      .catch((error) => {
        if (!active) return;
        setStatus("error");
        setMessage(error instanceof Error ? error.message : "Doğrulama bağlantısı geçersiz veya süresi dolmuş.");
      });

    return () => {
      active = false;
    };
  }, [token]);

  return (
    <section className="account-section account-link-result" aria-live="polite">
      <span>{brand.name} hesabı</span>
      <h1>{status === "success" ? "E-posta doğrulandı" : status === "error" ? "Bağlantı doğrulanamadı" : "Doğrulanıyor"}</h1>
      <p>{message}</p>
      {status !== "loading" && (
        <a className="h29-button h29-button--primary h29-button--md" href="/hesap/giris">
          Giriş ekranına git
        </a>
      )}
    </section>
  );
}
