"use client";

import { useState } from "react";
import type { PublicReview, PublicReviewPage } from "@/lib/product-review-data";
import { STORE_AUTHOR } from "@/lib/product-review-rules";
import { askerLabel } from "@/lib/product-qa-rules";
import { RatingStars } from "./rating-stars";
import styles from "./product-review.module.css";

const dateFormat = new Intl.DateTimeFormat("tr-TR", { day: "numeric", month: "long", year: "numeric" });

function formatDate(value: string) {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "" : dateFormat.format(date);
}

export function ReviewList({ slug, initial }: { slug: string; initial: PublicReviewPage | null }) {
  const [items, setItems] = useState<PublicReview[]>(initial?.items ?? []);
  const [page, setPage] = useState(initial?.page ?? 0);
  const [hasMore, setHasMore] = useState(initial?.hasMore ?? false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");

  async function loadMore() {
    setLoading(true);
    setError("");
    try {
      const response = await fetch(
        `/api/v1/catalog/products/${encodeURIComponent(slug)}/reviews?page=${page + 1}&size=10`,
        { headers: { Accept: "application/json" }, cache: "no-store" },
      );
      if (!response.ok) throw new Error(String(response.status));
      const next = await response.json() as PublicReviewPage;
      setItems((current) => {
        const known = new Set(current.map((item) => item.key));
        return [...current, ...next.items.filter((item) => !known.has(item.key))];
      });
      setPage(next.page);
      setHasMore(next.hasMore);
    } catch {
      setError("Değerlendirmeler yüklenemedi. Lütfen tekrar dene.");
    } finally {
      setLoading(false);
    }
  }

  if (!initial) {
    return <p className={styles.empty}>Değerlendirmeler şu anda yüklenemedi.</p>;
  }
  if (items.length === 0) {
    return <p className={styles.empty}>Bu ürün için henüz değerlendirme yok. Ürünü satın alıp teslim alanlar ilk değerlendirmeyi yazabilir.</p>;
  }

  return (
    <div>
      <ul className={styles.list}>
        {items.map((item) => (
          <li key={item.key} className={styles.item}>
            <div className={styles.meta}>
              <RatingStars value={item.rating} />
              <span className={styles.verified}>Satın alan müşteri</span>
              <span>{askerLabel(item.reviewerDisplay)}</span>
              {formatDate(item.reviewedAt) && <time dateTime={item.reviewedAt}>{formatDate(item.reviewedAt)}</time>}
            </div>
            {item.title && <p className={styles.itemTitle}>{item.title}</p>}
            {item.body && <p className={styles.itemBody}>{item.body}</p>}
            {item.reply && (
              <div className={styles.reply}>
                <strong>{STORE_AUTHOR}</strong>
                <p>{item.reply.body}</p>
                {formatDate(item.reply.repliedAt) && <time dateTime={item.reply.repliedAt}>{formatDate(item.reply.repliedAt)}</time>}
              </div>
            )}
          </li>
        ))}
      </ul>
      {error && <p className={styles.error} role="alert">{error}</p>}
      {hasMore && (
        <button className={styles.more} type="button" onClick={() => void loadMore()} disabled={loading}>
          {loading ? "Yükleniyor…" : "Daha fazla değerlendirme göster"}
        </button>
      )}
    </div>
  );
}
