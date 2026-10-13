"use client";

import { useCallback, useEffect, useState } from "react";
import { accountGet, accountMutation, type StockAlertItem } from "@/lib/account-client";

export function StockAlertsSection() {
  const [items, setItems] = useState<StockAlertItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [status, setStatus] = useState("");

  const load = useCallback(async () => {
    try {
      setItems(await accountGet<StockAlertItem[]>("stock-alerts"));
      setError("");
    } catch {
      setError("Stok habercilerin yüklenemedi.");
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { void load(); }, [load]);

  async function cancel(item: StockAlertItem) {
    setStatus("");
    try {
      await accountMutation(`stock-alerts/${encodeURIComponent(item.skuCode)}`, "DELETE");
      setStatus(`${item.productName} için stok haberi iptal edildi.`);
      await load();
    } catch {
      setError("Stok haberi iptal edilemedi. Lütfen tekrar dene.");
    }
  }

  return (
    <section className="account-section" id="stok-habercilerim" aria-labelledby="stok-habercilerim-baslik">
      <div className="account-section__heading"><div><span>Listelerim</span><h2 id="stok-habercilerim-baslik">Stok habercilerim</h2></div><strong>{items.length}</strong></div>
      <p role="status" aria-live="polite">{status}</p>
      {error && <p role="alert">{error}</p>}
      <div className="favorite-list">
        {items.map((item) => (
          <article key={item.skuCode}>
            <div>
              <span>Stoğa girince e-posta gönderilecek</span>
              <a href={`/urun/${item.productSlug}`}>{item.productName}</a>
              {item.variantKey && item.variantKey !== "default" && <small>{item.variantKey}</small>}
            </div>
            <button type="button" onClick={() => void cancel(item)}>Haberi iptal et</button>
          </article>
        ))}
        {!loading && items.length === 0 && <div className="account-empty">Aktif stok haberin yok. Tükenmiş bir ürünün sayfasında “Gelince haber ver” seçeneğini kullanabilirsin.</div>}
      </div>
    </section>
  );
}
