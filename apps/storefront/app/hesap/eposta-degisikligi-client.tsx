"use client";

import { useState } from "react";
import { accountMutation } from "@/lib/account-client";

type Mode = "confirm" | "cancel";

const copy: Record<Mode, { title: string; intro: string; action: string; done: string; doneTitle: string }> = {
  confirm: {
    title: "Yeni e-posta adresini onayla",
    intro: "Giriş adresini bu bağlantının gönderildiği adresle değiştirmek için onayla. Onayladığında diğer cihazlardaki oturumların kapatılır ve eski adresine bilgi verilir.",
    action: "Değişikliği onayla",
    doneTitle: "Giriş adresin değişti",
    done: "Yeni adresinle giriş yapabilirsin. Parolan aynı kaldı.",
  },
  cancel: {
    title: "E-posta değişikliğini iptal et",
    intro: "Hesabın için istenen e-posta adresi değişikliği iptal edilecek ve onay bağlantısı çalışmayacak. Bu isteği sen yapmadıysan parolanı da değiştirmeni öneririz.",
    action: "Değişikliği iptal et",
    doneTitle: "Değişiklik iptal edildi",
    done: "Giriş adresin değişmedi.",
  },
};

/** Opens from a mailed link. The action needs an explicit click so mail scanners that follow links cannot trigger it. */
export function EmailChangeLinkClient({ token, mode }: { token: string; mode: Mode }) {
  const [status, setStatus] = useState<"idle" | "busy" | "success" | "error">(token ? "idle" : "error");
  const [message, setMessage] = useState(token ? "" : "Bağlantı eksik veya hatalı.");
  const text = copy[mode];

  async function run() {
    setStatus("busy");
    try {
      await accountMutation(mode === "confirm" ? "email-change/confirm" : "email-change/cancel", "POST", { token });
      setStatus("success");
    } catch (error) {
      setStatus("error");
      const code = (error as { status?: number }).status;
      setMessage(
        code === 429
          ? "Çok fazla deneme yapıldı. Lütfen biraz sonra tekrar dene."
          : error instanceof Error && error.message
            ? error.message
            : "Bağlantı geçersiz, kullanılmış veya süresi dolmuş.",
      );
    }
  }

  return (
    <section className="account-section account-link-result" aria-live="polite">
      <span>29 Harf hesabı</span>
      <h1>{status === "success" ? text.doneTitle : status === "error" ? "Bağlantı kullanılamadı" : text.title}</h1>
      {status === "success" && <p>{text.done}</p>}
      {status === "error" && <p role="alert">{message}</p>}
      {(status === "idle" || status === "busy") && <p>{text.intro}</p>}
      {(status === "idle" || status === "busy") && (
        <button type="button" className="h29-button h29-button--primary h29-button--md" onClick={run} disabled={status === "busy"}>
          {text.action}
        </button>
      )}
      {(status === "success" || status === "error") && (
        <a className="h29-button h29-button--primary h29-button--md" href={mode === "confirm" && status === "success" ? "/hesap/giris" : "/hesabim"}>
          {mode === "confirm" && status === "success" ? "Giriş ekranına git" : "Hesabıma git"}
        </a>
      )}
    </section>
  );
}
