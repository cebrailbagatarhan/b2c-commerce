"use client";

import { useEffect, useState } from "react";
import { accountGet } from "@/lib/account-client";
import type { AwaitingProduct, MyReview } from "@/lib/product-review-data";
import { reviewStatusLabel, starsLabel } from "@/lib/product-review-rules";

type Page = { items: MyReview[]; totalItems: number };

/**
 * "Değerlendirmelerim" and "Değerlendirme bekleyen ürünler": own reviews with their moderation
 * status, and delivered purchases that can still be reviewed (the server decides eligibility).
 */
export function ProductReviewsSection() {
  const [page, setPage] = useState<Page | null>(null);
  const [awaiting, setAwaiting] = useState<AwaitingProduct[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    Promise.all([
      accountGet<Page>("product-reviews?page=0&size=20"),
      accountGet<{ items: AwaitingProduct[] }>("product-reviews/awaiting"),
    ])
      .then(([mine, waiting]) => {
        if (!active) return;
        // Defensive: an unexpected body shape must never break the whole account page.
        setPage({ items: Array.isArray(mine?.items) ? mine.items : [], totalItems: Number(mine?.totalItems) || 0 });
        setAwaiting(Array.isArray(waiting?.items) ? waiting.items : []);
        setError("");
      })
      .catch(() => { if (active) setError("Değerlendirmelerim yüklenemedi."); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, []);

  const items = page?.items ?? [];
  return (
    <>
      <section className="account-section" id="degerlendirme-bekleyenler" aria-labelledby="degerlendirme-bekleyenler-baslik">
        <div className="account-section__heading"><div><span>Satın aldıklarım</span><h2 id="degerlendirme-bekleyenler-baslik">Değerlendirme bekleyen ürünler</h2></div><strong>{awaiting.length}</strong></div>
        {error && <p role="alert">{error}</p>}
        <div className="favorite-list">
          {awaiting.map((item) => (
            <article key={item.productSlug}>
              <div>
                <span>Teslim edildi</span>
                <a href={`/urun/${encodeURIComponent(item.productSlug)}#degerlendirmeler`}>{item.productName}</a>
                <small>Ürün sayfasından puan verebilir ve yorum yazabilirsin.</small>
              </div>
            </article>
          ))}
          {!loading && !error && awaiting.length === 0 && <div className="account-empty">Değerlendirmeni bekleyen ürün yok. Teslim aldığın ürünler burada görünür.</div>}
        </div>
      </section>

      <section className="account-section" id="degerlendirmelerim" aria-labelledby="degerlendirmelerim-baslik">
        <div className="account-section__heading"><div><span>Listelerim</span><h2 id="degerlendirmelerim-baslik">Değerlendirmelerim</h2></div><strong>{page?.totalItems ?? 0}</strong></div>
        <div className="favorite-list">
          {items.map((item) => (
            <article key={item.key}>
              <div>
                <span>{reviewStatusLabel(item.status)}</span>
                <a href={`/urun/${encodeURIComponent(item.productSlug)}#degerlendirmeler`}>{item.productName}</a>
                <small>{starsLabel(item.rating)}</small>
                {item.title && <small>{item.title}</small>}
                {item.body && <small>{item.body}</small>}
                {item.status === "REJECTED" && item.rejectReason && <small>Gerekçe: {item.rejectReason}</small>}
                {item.status === "PUBLISHED" && !item.countsTowardRating && <small>Bu ürünün ödemesi iade edildiği için puana sayılmıyor.</small>}
                {item.reply && <small>{item.reply.author}: {item.reply.body}</small>}
              </div>
            </article>
          ))}
          {!loading && !error && items.length === 0 && <div className="account-empty">Henüz değerlendirme yazmadın. Teslim aldığın ürünleri ürün sayfasından değerlendirebilirsin.</div>}
        </div>
      </section>
    </>
  );
}
