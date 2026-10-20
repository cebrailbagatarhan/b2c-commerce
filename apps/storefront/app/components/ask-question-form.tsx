"use client";

import { brand } from "@29harf/ui/brand";
import { useEffect, useRef, useState, type FormEvent } from "react";
import { accountGet, accountMutation } from "@/lib/account-client";
import { newRequestId, normalizeQuestion, QUESTION_MAX, QUESTION_MIN, validateQuestion } from "@/lib/product-qa-rules";
import { safeNext } from "@/lib/safe-next";
import styles from "./product-qa.module.css";

/** "Soru sor" form. Logged-out visitors get a login link that returns to this product. */
export function AskQuestionForm({ slug }: { slug: string }) {
  const [signedIn, setSignedIn] = useState<boolean | null>(null);
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [done, setDone] = useState("");
  // One id per question attempt: a retry after a network error is idempotent on the server.
  const requestId = useRef<string>("");

  useEffect(() => {
    let active = true;
    accountGet("me")
      .then(() => { if (active) setSignedIn(true); })
      .catch((requestError: Error & { status?: number }) => {
        if (active) setSignedIn(requestError.status === 401 ? false : null);
      });
    return () => { active = false; };
  }, []);

  const loginHref = `/hesap/giris?next=${encodeURIComponent(safeNext(`/urun/${slug}#soru-cevap`) ?? "/")}`;

  if (signedIn === false) {
    return (
      <div className={styles.ask}>
        <p>Satıcıya soru sormak için giriş yapman gerekir.</p>
        <a className={styles.primary} href={loginHref}>Giriş yap ve soru sor</a>
      </div>
    );
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setDone("");
    const problem = validateQuestion(text);
    if (problem) { setError(problem); return; }
    if (!requestId.current) requestId.current = newRequestId();
    setError("");
    setBusy(true);
    try {
      await accountMutation("product-questions", "POST", {
        productSlug: slug,
        question: normalizeQuestion(text),
        clientRequestId: requestId.current,
      });
      requestId.current = "";
      setText("");
      setDone("Sorunuz incelendikten sonra yayımlanacak.");
    } catch (requestError) {
      const status = (requestError as Error & { status?: number }).status;
      if (status === 401) { window.location.href = loginHref; return; }
      if (status !== undefined && status < 500 && status !== 429) requestId.current = "";
      setError(status === 429
        ? "Çok fazla soru gönderdin. Lütfen biraz sonra tekrar dene."
        : (requestError as Error).message || "Soru gönderilemedi. Lütfen tekrar dene.");
    } finally {
      setBusy(false);
    }
  }

  const length = normalizeQuestion(text).length;
  return (
    <form className={styles.ask} onSubmit={(event) => void submit(event)} noValidate>
      <h3>Satıcıya soru sor</h3>
      <label htmlFor="urun-sorusu">
        <span>Ürünle ilgili sorun</span>
        <textarea
          id="urun-sorusu"
          name="question"
          rows={4}
          maxLength={QUESTION_MAX + 200}
          value={text}
          onChange={(event) => { setText(event.target.value); setDone(""); }}
          aria-describedby="urun-sorusu-yardim urun-sorusu-hata"
          aria-invalid={error ? true : undefined}
          disabled={busy}
        />
      </label>
      <p id="urun-sorusu-yardim" className={styles.hint}>
        En az {QUESTION_MIN} karakter. Bağlantı ve kişisel iletişim bilgisi paylaşma. Soruların yalnızca {brand.name} yanıtlar;
        sorun incelendikten sonra yayımlanır. ({length}/{QUESTION_MAX})
      </p>
      <p id="urun-sorusu-hata" className={styles.error} role="alert">{error}</p>
      <p className={styles.success} role="status" aria-live="polite">{done}</p>
      <button className={styles.primary} type="submit" disabled={busy || signedIn === null}>
        {busy ? "Gönderiliyor…" : "Soruyu gönder"}
      </button>
    </form>
  );
}
