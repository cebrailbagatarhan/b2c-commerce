"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { accountGet, accountMutation } from "@/lib/account-client";
import type { AwaitingProduct, MyReview } from "@/lib/product-review-data";
import {
  newReviewRequestId, normalizeReviewText, REVIEW_BODY_MAX, REVIEW_TITLE_MAX, reviewStatusLabel, validateReview,
} from "@/lib/product-review-rules";
import { safeNext } from "@/lib/safe-next";
import styles from "./product-review.module.css";

type Access =
  | { kind: "loading" }
  | { kind: "signed-out" }
  | { kind: "unknown" }
  | { kind: "can-review" }
  | { kind: "already"; review: MyReview }
  | { kind: "submitted" }
  | { kind: "not-eligible" };

/**
 * "Değerlendirme yaz" form. Only customers with a delivered, paid, not fully refunded purchase of
 * this product see the form; everyone else gets a short explanation. The server decides again.
 */
export function WriteReviewForm({ slug }: { slug: string }) {
  const [access, setAccess] = useState<Access>({ kind: "loading" });
  const [rating, setRating] = useState(0);
  const [title, setTitle] = useState("");
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [done, setDone] = useState("");
  // One id per attempt: a retry after a network error is idempotent on the server.
  const requestId = useRef<string>("");

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        await accountGet("me");
      } catch (requestError) {
        const status = (requestError as Error & { status?: number }).status;
        if (active) setAccess({ kind: status === 401 ? "signed-out" : "unknown" });
        return;
      }
      try {
        const [awaiting, mine] = await Promise.all([
          accountGet<{ items: AwaitingProduct[] }>("product-reviews/awaiting"),
          accountGet<{ items: MyReview[] }>("product-reviews?page=0&size=50"),
        ]);
        if (!active) return;
        const own = (Array.isArray(mine?.items) ? mine.items : []).find((item) => item.productSlug === slug);
        if (own) setAccess({ kind: "already", review: own });
        else if ((Array.isArray(awaiting?.items) ? awaiting.items : []).some((item) => item.productSlug === slug)) setAccess({ kind: "can-review" });
        else setAccess({ kind: "not-eligible" });
      } catch {
        if (active) setAccess({ kind: "unknown" });
      }
    })();
    return () => { active = false; };
  }, [slug]);

  const loginHref = `/hesap/giris?next=${encodeURIComponent(safeNext(`/urun/${slug}#degerlendirmeler`) ?? "/")}`;

  if (access.kind === "loading") return null;
  if (access.kind === "signed-out") {
    return (
      <div className={styles.form}>
        <p className={styles.notice}>Değerlendirme yazmak için giriş yapman gerekir. Yalnızca ürünü satın alıp teslim alan müşteriler değerlendirme yazabilir.</p>
        <a className={styles.primary} href={loginHref}>Giriş yap</a>
      </div>
    );
  }
  if (access.kind === "unknown") return null;
  if (access.kind === "submitted") {
    return <p className={styles.success} role="status">Değerlendirmen alındı. İncelendikten sonra yayımlanacak. Teşekkürler!</p>;
  }
  if (access.kind === "not-eligible") {
    return <p className={styles.notice}>Yalnızca bu ürünü satın alıp teslim alan müşteriler değerlendirme yazabilir. Teslimattan sonra “Hesabım &gt; Değerlendirme bekleyen ürünler” bölümünde görünür.</p>;
  }
  if (access.kind === "already") {
    return (
      <p className={styles.notice} role="status">
        Bu ürünü değerlendirdin: {access.review.rating}/5 — {reviewStatusLabel(access.review.status)}.
        {access.review.status === "REJECTED" && access.review.rejectReason ? ` Gerekçe: ${access.review.rejectReason}` : ""}
      </p>
    );
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setDone("");
    const problem = validateReview(rating, title, text);
    if (problem) { setError(problem); return; }
    if (!requestId.current) requestId.current = newReviewRequestId();
    setError("");
    setBusy(true);
    try {
      const cleanTitle = normalizeReviewText(title);
      const cleanText = normalizeReviewText(text);
      await accountMutation("product-reviews", "POST", {
        productSlug: slug,
        rating,
        title: cleanTitle || null,
        body: cleanText || null,
        clientRequestId: requestId.current,
      });
      requestId.current = "";
      setRating(0); setTitle(""); setText("");
      setAccess({ kind: "submitted" });
    } catch (requestError) {
      const status = (requestError as Error & { status?: number }).status;
      if (status === 401) { window.location.href = loginHref; return; }
      if (status !== undefined && status < 500 && status !== 429) requestId.current = "";
      setError(status === 429
        ? "Çok fazla değerlendirme gönderdin. Lütfen biraz sonra tekrar dene."
        : (requestError as Error).message || "Değerlendirme gönderilemedi. Lütfen tekrar dene.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <form className={styles.form} onSubmit={(event) => void submit(event)} noValidate>
      <h3>Ürünü değerlendir</h3>
      <fieldset>
        <legend>Puanın (zorunlu)</legend>
        <div className={styles.picker}>
          {[1, 2, 3, 4, 5].map((value) => (
            <label key={value}>
              <input
                type="radio" name="rating" value={value} checked={rating === value}
                onChange={() => { setRating(value); setDone(""); }} disabled={busy}
                aria-describedby="degerlendirme-hata"
              />
              <span>{value} yıldız</span>
            </label>
          ))}
        </div>
      </fieldset>
      <label htmlFor="degerlendirme-baslik">
        <span>Başlık (isteğe bağlı)</span>
        <input id="degerlendirme-baslik" type="text" value={title} maxLength={REVIEW_TITLE_MAX + 40}
          onChange={(event) => { setTitle(event.target.value); setDone(""); }} disabled={busy} />
      </label>
      <label htmlFor="degerlendirme-metin">
        <span>Yorumun (isteğe bağlı)</span>
        <textarea id="degerlendirme-metin" rows={4} maxLength={REVIEW_BODY_MAX + 200} value={text}
          onChange={(event) => { setText(event.target.value); setDone(""); }}
          aria-describedby="degerlendirme-yardim degerlendirme-hata" disabled={busy} />
      </label>
      <p id="degerlendirme-yardim" className={styles.hint}>
        Yorum yazarsan en az 10 karakter olmalı. Bağlantı ve kişisel iletişim bilgisi paylaşma. Değerlendirmen incelendikten sonra
        adının baş harfleriyle yayımlanır. ({normalizeReviewText(text).length}/{REVIEW_BODY_MAX})
      </p>
      <p id="degerlendirme-hata" className={styles.error} role="alert">{error}</p>
      <p className={styles.success} role="status" aria-live="polite">{done}</p>
      <button className={styles.primary} type="submit" disabled={busy}>
        {busy ? "Gönderiliyor…" : "Değerlendirmeyi gönder"}
      </button>
    </form>
  );
}
