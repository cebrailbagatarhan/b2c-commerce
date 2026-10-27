"use client";

import { useState } from "react";
import { filterHelpFaqs, HELP_FAQS } from "@/lib/help-faq";

export function HelpFaqSearch() {
  const [query, setQuery] = useState("");
  const matches = filterHelpFaqs(HELP_FAQS, query);

  return (
    <section className="account-section" aria-labelledby="help-faq-title">
      <div className="account-section__heading"><div><span>Alışveriş</span><h2 id="help-faq-title">Sık sorulanlar</h2></div></div>
      <label className="help-faq-search" htmlFor="help-faq-query">
        <span>Sorularda ara</span>
        <input id="help-faq-query" type="search" value={query} onChange={(event) => setQuery(event.target.value)} placeholder="Örn. sipariş, sepet, favoriler" autoComplete="off" />
      </label>
      <p className="help-faq-count" role="status" aria-live="polite">{matches.length} soru gösteriliyor.</p>
      <div className="favorite-list">
        {matches.map(({ question, answer }) => (
          <article key={question}><div><strong>{question}</strong><small>{answer}</small></div></article>
        ))}
        {matches.length === 0 && <p>Aramana uygun soru bulunamadı. Başka bir kelime deneyebilirsin.</p>}
      </div>
    </section>
  );
}
