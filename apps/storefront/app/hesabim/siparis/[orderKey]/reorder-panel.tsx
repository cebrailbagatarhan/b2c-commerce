"use client";

import { useState } from "react";
import { Button } from "@29harf/ui";
import { useCart } from "@/app/cart/cart-provider";
import { reorderToCart, type ReorderOutcome, type ReorderResult } from "@/lib/cart-client";
import { reasonLabel, reorderHeadline } from "@/lib/reorder-summary";

function OutcomeList({ title, items, showQuantity }: { title: string; items: ReorderOutcome[]; showQuantity: boolean }) {
  if (items.length === 0) return null;
  return (
    <div>
      <strong>{title}</strong>
      <ul>
        {items.map((item) => (
          <li key={item.skuCode}>
            {item.productName}
            {showQuantity ? ` — ${item.quantity}/${item.requested} adet` : ""}
            {item.reason ? ` (${reasonLabel(item.reason)})` : ""}
          </li>
        ))}
      </ul>
    </div>
  );
}

export function ReorderPanel({ orderKey }: { orderKey: string }) {
  const { refresh } = useCart();
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<ReorderResult | null>(null);
  const [error, setError] = useState("");

  async function reorder() {
    if (busy) return;
    setBusy(true);
    setError("");
    try {
      setResult(await reorderToCart(orderKey));
      await refresh();
    } catch (requestError) {
      setResult(null);
      setError(requestError instanceof Error ? requestError.message : "Ürünler sepete eklenemedi.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="account-section" aria-labelledby="reorder-title">
      <div className="account-section__heading">
        <div><span>Hızlı alışveriş</span><h2 id="reorder-title">Aynı ürünleri yeniden al</h2></div>
      </div>
      <p>Siparişteki ürünler sepetine bugünkü fiyat ve stokla eklenir; eski sipariş fiyatları kullanılmaz.</p>
      <Button variant="secondary" disabled={busy} onClick={() => void reorder()}>
        {busy ? "Ekleniyor…" : "Tekrar sipariş ver"}
      </Button>
      <div aria-live="polite">
        {error && <p className="account-message" role="alert">{error}</p>}
        {result && (
          <div className="account-message" role="status">
            <p>{reorderHeadline(result)}</p>
            <OutcomeList title="Eklenen ürünler" items={result.added} showQuantity={false} />
            <OutcomeList title="Adedi değişen ürünler" items={result.reduced} showQuantity />
            <OutcomeList title="Eklenemeyen ürünler" items={result.skipped} showQuantity={false} />
            <p><a href="/sepet">Sepete git →</a></p>
          </div>
        )}
      </div>
    </section>
  );
}
