"use client";

import { useEffect, useState } from "react";
import { Button } from "@29harf/ui";
import {
  demoOutcome,
  getOrder,
  paymentConfig,
  type OrderPaymentView,
  type PaymentConfig,
} from "@/lib/payment-client";

import styles from "../payment.module.css";

function money(value: number | null | undefined) {
  return new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(value ?? 0);
}

export function DemoPayment({ orderKey }: { orderKey: string }) {
  const [config, setConfig] = useState<PaymentConfig | null>(null);
  const [order, setOrder] = useState<OrderPaymentView | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");

  useEffect(() => {
    void paymentConfig().then(setConfig);
    if (!orderKey) return;
    getOrder(orderKey).then(setOrder).catch((error: Error & { status?: number }) => {
      if (error.status === 401) {
        window.location.href = `/hesap/giris?next=${encodeURIComponent(`/odeme/demo?siparis=${orderKey}`)}`;
        return;
      }
      setMessage(error.message);
    });
  }, [orderKey]);

  async function choose(outcome: "SUCCEEDED" | "FAILED" | "CANCELLED") {
    setBusy(true);
    setMessage("");
    try {
      await demoOutcome(orderKey, outcome);
      window.location.assign(`/odeme/sonuc?siparis=${encodeURIComponent(orderKey)}`);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Demo ödeme tamamlanamadı.");
      setBusy(false);
    }
  }

  if (config && !config.demo) {
    return (
      <section className={styles.card}>
        <h1>Gerçek ödeme henüz kapalı</h1>
        <p>Demo ödeme yalnızca yerel ve önizleme ortamlarında kullanılabilir.</p>
        <a href="/sepet">Sepete dön</a>
      </section>
    );
  }

  return (
    <section className={styles.card} aria-labelledby="demo-payment-title">
      <div className={styles.demoBanner} role="note">
        <strong>Demo ödeme — gerçek para çekilmez</strong>
        <span>Bu sayfa demo sağlayıcıyı taklit eder. Kart bilgisi girmeyin; aşağıdan bir sonuç seçin.</span>
      </div>
      <h1 id="demo-payment-title">Demo ödeme</h1>
      {order && (
        <>
          <p>Sipariş: <code>{order.orderKey}</code></p>
          <p className={styles.amount}>{money(order.grandTotal)}</p>
        </>
      )}
      {message && <p role="alert">{message}</p>}
      <div className={styles.actions}>
        <Button size="lg" disabled={busy || !order} onClick={() => void choose("SUCCEEDED")}>
          Ödemeyi başarılı say
        </Button>
        <Button size="lg" variant="secondary" disabled={busy || !order} onClick={() => void choose("FAILED")}>
          Ödemeyi reddet
        </Button>
        <Button size="lg" variant="secondary" disabled={busy || !order} onClick={() => void choose("CANCELLED")}>
          Ödemeden vazgeç
        </Button>
      </div>
      <p><small>Seçimin sunucuya imzalı bir bildirim olarak iletilir; sipariş yalnızca bu bildirim doğrulanınca ödendi olur.</small></p>
    </section>
  );
}
