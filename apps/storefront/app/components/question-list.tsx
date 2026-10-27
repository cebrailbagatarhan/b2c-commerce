"use client";

import { useState } from "react";
import type { PublicQuestion, PublicQuestionPage } from "@/lib/product-qa-data";
import { askerLabel, STAFF_AUTHOR } from "@/lib/product-qa-rules";
import styles from "./product-qa.module.css";

const dateFormat = new Intl.DateTimeFormat("tr-TR", { day: "numeric", month: "long", year: "numeric" });

function formatDate(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "" : dateFormat.format(date);
}

export function QuestionList({ slug, initial }: { slug: string; initial: PublicQuestionPage | null }) {
  const [items, setItems] = useState<PublicQuestion[]>(initial?.items ?? []);
  const [page, setPage] = useState(initial?.page ?? 0);
  const [hasMore, setHasMore] = useState(initial?.hasMore ?? false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  async function loadMore() {
    setLoading(true);
    setError("");
    try {
      const response = await fetch(
        `/api/v1/catalog/products/${encodeURIComponent(slug)}/questions?page=${page + 1}&size=10`,
        { headers: { Accept: "application/json" }, cache: "no-store" },
      );
      if (!response.ok) throw new Error(String(response.status));
      const next = await response.json() as PublicQuestionPage;
      setItems((current) => {
        const known = new Set(current.map((item) => item.key));
        return [...current, ...next.items.filter((item) => !known.has(item.key))];
      });
      setPage(next.page);
      setHasMore(next.hasMore);
    } catch {
      setError("Sorular yüklenemedi. Lütfen tekrar dene.");
    } finally {
      setLoading(false);
    }
  }

  if (!initial) {
    return <p className={styles.empty}>Sorular şu anda yüklenemedi. Aşağıdan yine de soru sorabilirsin.</p>;
  }
  if (items.length === 0) {
    return <p className={styles.empty}>Bu ürün için henüz yayımlanmış soru yok. İlk soruyu sen sorabilirsin.</p>;
  }

  return (
    <div>
      <ul className={styles.list}>
        {items.map((item) => (
          <li key={item.key} className={styles.item}>
            <div className={styles.meta}>
              <span className={item.answer ? styles.answered : styles.waiting}>
                {item.answer ? "Cevaplandı" : "Cevap bekleniyor"}
              </span>
              <span>{askerLabel(item.askerDisplay)}</span>
              {formatDate(item.askedAt) && <time dateTime={item.askedAt}>{formatDate(item.askedAt)}</time>}
            </div>
            <p className={styles.question}>{item.question}</p>
            {item.answer && (
              <div className={styles.answer}>
                <strong>{STAFF_AUTHOR}</strong>
                <p>{item.answer.body}</p>
                {formatDate(item.answer.answeredAt) && (
                  <time dateTime={item.answer.answeredAt}>{formatDate(item.answer.answeredAt)}</time>
                )}
              </div>
            )}
          </li>
        ))}
      </ul>
      {error && <p className={styles.error} role="alert">{error}</p>}
      {hasMore && (
        <button className={styles.more} type="button" onClick={() => void loadMore()} disabled={loading}>
          {loading ? "Yükleniyor…" : "Daha fazla soru göster"}
        </button>
      )}
    </div>
  );
}
