"use client";

import { useCallback, useEffect, useState } from "react";
import { accountGet, accountMutation } from "@/lib/account-client";
import { formatDemoPrice } from "@/lib/demo-catalog";
import { priceAlertSummary, sanitizePriceAlerts, type PriceAlertItem } from "@/lib/price-alert";

const formatTl = (value: number) => formatDemoPrice(Math.round(value * 100));

export function PriceAlertsSection() {
  const [items, setItems] = useState<PriceAlertItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [status, setStatus] = useState("");

  const load = useCallback(async () => {
    try {
      setItems(sanitizePriceAlerts(await accountGet<unknown>("price-alerts")));
      setError("");
    } catch {
      setError("Fiyat alarmların yüklenemedi.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { void load(); }, [load]);

  async function cancel(item: PriceAlertItem) {
    setStatus("");
    try {
      await accountMutation(`price-alerts/${encodeURIComponent(item.skuCode)}`, "DELETE");
      setStatus(`${item.productName} için fiyat alarmı iptal edildi.`);
      await load();
    } catch {
      setError("Fiyat alarmı iptal edilemedi. Lütfen tekrar dene.");
    }
  }

  return (
    <section className="account-section" id="fiyat-alarmlarim" aria-labelledby="fiyat-alarmlarim-baslik">
      <div className="account-section__heading"><div><span>Listelerim</span><h2 id="fiyat-alarmlarim-baslik">Fiyat alarmlarım</h2></div><strong>{items.length}</strong></div>
      <p role="status" aria-live="polite">{status}</p>
      {error && <p role="alert">{error}</p>}
      <div className="favorite-list">
        {items.map((item) => (
          <article key={item.skuCode}>
            <div>
              <span>{priceAlertSummary(item, formatTl)}</span>
              <a href={`/urun/${item.productSlug}`}>{item.productName}</a>
              {item.variantKey && item.variantKey !== "default" && <small>{item.variantKey}</small>}
              {item.currentPrice !== null && <small>Güncel fiyat: {formatTl(item.currentPrice)}</small>}
            </div>
            <button type="button" onClick={() => void cancel(item)}>Alarmı iptal et</button>
          </article>
        ))}
        {!loading && items.length === 0 && <div className="account-empty">Aktif fiyat alarmın yok. Bir ürün sayfasında “Fiyatı düşünce haber ver” seçeneğini kullanabilirsin.</div>}
      </div>
    </section>
  );
}
