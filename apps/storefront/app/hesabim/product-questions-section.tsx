"use client";

import { useEffect, useState } from "react";
import { accountGet } from "@/lib/account-client";
import type { MyQuestion } from "@/lib/product-qa-data";
import { statusLabel } from "@/lib/product-qa-rules";

type Page = { items: MyQuestion[]; totalItems: number };

/** "Sorularım": the customer's own product questions and their moderation status. */
export function ProductQuestionsSection() {
  const [page, setPage] = useState<Page | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    accountGet<Page>("product-questions?page=0&size=20")
      .then((result) => { if (active) { setPage(result); setError(""); } })
      .catch(() => { if (active) setError("Sorularım yüklenemedi."); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, []);

  const items = page?.items ?? [];
  return (
    <section className="account-section" id="sorularim" aria-labelledby="sorularim-baslik">
      <div className="account-section__heading"><div><span>Listelerim</span><h2 id="sorularim-baslik">Sorularım</h2></div><strong>{page?.totalItems ?? 0}</strong></div>
      {error && <p role="alert">{error}</p>}
      <div className="favorite-list">
        {items.map((item) => (
          <article key={item.key}>
            <div>
              <span>{statusLabel(item.status)}</span>
              <a href={`/urun/${encodeURIComponent(item.productSlug)}#soru-cevap`}>{item.productName}</a>
              <small>{item.question}</small>
              {item.status === "REJECTED" && item.rejectReason && <small>Gerekçe: {item.rejectReason}</small>}
              {item.answer && <small>{item.answer.author}: {item.answer.body}</small>}
            </div>
          </article>
        ))}
        {!loading && !error && items.length === 0 && <div className="account-empty">Henüz soru sormadın. Ürün sayfasındaki “Soru &amp; Cevap” bölümünden satıcıya soru sorabilirsin.</div>}
      </div>
    </section>
  );
}
