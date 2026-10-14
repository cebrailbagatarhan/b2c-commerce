"use client";

import { useCallback, useEffect, useState } from "react";
import { adminGet } from "../../lib/admin-client";
import { date } from "./admin-format";

type DevMailboxMessage = { id: number; receivedAt: string; recipientMasked: string; subject: string; body: string };

/** Local/preview only: the backend exposes this route only with MAIL_PROVIDER=dev-mailbox. */
export function DevMailboxScreen() {
  const [messages, setMessages] = useState<DevMailboxMessage[] | null>(null);
  const [state, setState] = useState<"loading" | "ready" | "disabled" | "error">("loading");
  const [error, setError] = useState("");

  const load = useCallback(async (signal?: AbortSignal) => {
    setState("loading");
    try {
      const result = await adminGet<DevMailboxMessage[]>("dev-mailbox?limit=50", signal);
      if (signal?.aborted) return;
      setMessages(result);
      setState("ready");
    } catch (reason) {
      if (signal?.aborted) return;
      if ((reason as { status?: number }).status === 404) {
        setState("disabled");
        return;
      }
      setError(reason instanceof Error ? reason.message : "Posta kutusu yüklenemedi.");
      setState("error");
    }
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load]);

  if (state === "loading") {
    return <section className="admin-section admin-page-state" aria-busy="true"><p role="status">Veriler yükleniyor…</p></section>;
  }
  if (state === "disabled") {
    return (
      <section className="admin-section admin-page-state">
        <h1>Geliştirme posta kutusu</h1>
        <p role="status">Bu özellik kapalı. Yalnızca yerel/önizleme kurulumunda <code>MAIL_PROVIDER=dev-mailbox</code> ile açılır; canlıda hiçbir zaman çalışmaz.</p>
      </section>
    );
  }
  if (state === "error") {
    return (
      <section className="admin-section admin-page-state">
        <h1>Veriler yüklenemedi</h1>
        <p role="alert">{error}</p>
        <button type="button" className="primary-action" onClick={() => void load()}>Tekrar dene</button>
      </section>
    );
  }

  return (
    <section className="admin-section" id="admin-dev-mailbox">
      <div className="admin-section-heading">
        <div><span>Yalnızca yerel / önizleme</span><h1>Geliştirme posta kutusu</h1></div>
        <button type="button" className="table-action" onClick={() => void load()}>Yenile</button>
      </div>
      <p>Gerçek e-posta gönderilmez. Son {messages?.length ?? 0} mesaj bellekte tutulur ve yeniden başlatmada silinir; alıcı maskelidir, gövde doğrulama/sıfırlama bağlantılarını içerir.</p>
      {(messages ?? []).length === 0 && <p>Henüz mesaj yok. Bildirim işçisi (<code>NOTIFICATION_WORKER_ENABLED=true</code>) bir e-posta işlediğinde burada görünür.</p>}
      <ul className="dev-mailbox-list">
        {(messages ?? []).map((message) => (
          <li key={message.id}>
            <details>
              <summary><strong>{message.subject}</strong> · {message.recipientMasked} · {date(message.receivedAt)}</summary>
              <pre className="dev-mailbox-body" tabIndex={0}>{message.body}</pre>
            </details>
          </li>
        ))}
      </ul>
    </section>
  );
}
