"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { Button } from "@29harf/ui";
import {
  clearCheckoutIdempotencyKey,
  getOrder,
  goToPayment,
  startPayment,
  type OrderPaymentView,
} from "@/lib/payment-client";

import styles from "../payment.module.css";

const POLL_INTERVAL_MS = 2000;
const POLL_LIMIT = 30;

function money(value: number | null | undefined) {
  return new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(value ?? 0);
}

/**
 * The browser return is not proof of payment. This view only reports "ödendi" when the
 * backend order status is PAID, which only a verified provider notification can set.
 */
export function PaymentResult({ orderKey }: { orderKey: string }) {
  const [order, setOrder] = useState<OrderPaymentView | null>(null);
  const [message, setMessage] = useState("");
  const [polls, setPolls] = useState(0);
  const [busy, setBusy] = useState(false);
  const timer = useRef<ReturnType<typeof setTimeout> | null>(null);

  const refresh = useCallback(async () => {
    try {
      const next = await getOrder(orderKey);
      setOrder(next);
      setMessage("");
      return next;
    } catch (error) {
      const status = (error as Error & { status?: number }).status;
      if (status === 401) {
        window.location.href = `/hesap/giris?next=${encodeURIComponent(`/odeme/sonuc?siparis=${orderKey}`)}`;
        return null;
      }
      setMessage(error instanceof Error ? error.message : "Sipariş durumu alınamadı.");
      return null;
    }
  }, [orderKey]);

  const settled = order !== null && (
    order.status !== "AWAITING_PAYMENT"
    || order.paymentStatus === "FAILED"
    || order.paymentStatus === "CANCELLED"
  );

  useEffect(() => {
    if (!orderKey || settled || polls >= POLL_LIMIT) return;
    timer.current = setTimeout(async () => {
      await refresh();
      setPolls((value) => value + 1);
    }, polls === 0 ? 0 : POLL_INTERVAL_MS);
    return () => { if (timer.current) clearTimeout(timer.current); };
  }, [orderKey, settled, polls, refresh]);

  useEffect(() => {
    if (order?.status === "PAID") clearCheckoutIdempotencyKey();
  }, [order?.status]);

  async function retry() {
    setBusy(true);
    setMessage("");
    try {
      const started = await startPayment(orderKey);
      goToPayment(started.redirectUrl);
    } catch (error) {
      setMessage(error instanceof Error ? error.message : "Ödeme yeniden başlatılamadı.");
      setBusy(false);
    }
  }

  if (!orderKey) {
    return (
      <section className={styles.card}>
        <h1>Sipariş bulunamadı</h1>
        <a href="/hesabim">Hesabıma git</a>
      </section>
    );
  }

  return (
    <section className={styles.card} aria-labelledby="payment-result-title" aria-live="polite">
      <h1 id="payment-result-title">Ödeme durumu</h1>
      {message && <p role="alert">{message}</p>}

      {order?.status === "PAID" && (
        <div className={`${styles.status} ${styles.statusPaid}`} role="status">
          <strong>Ödemeniz alındı, siparişiniz ödendi.</strong>
          <span>Toplam: {money(order.grandTotal)}</span>
        </div>
      )}

      {order?.status === "PAYMENT_REVIEW" && (
        <div className={`${styles.status} ${styles.statusWarn}`} role="status">
          <strong>Ödemeniz inceleniyor.</strong>
          <span>Ödeme bildirimi otomatik uygulanamadı; ekibimiz siparişinizi kontrol edecek ve sizinle iletişime geçecek.</span>
        </div>
      )}

      {order?.status === "AWAITING_PAYMENT" && (order.paymentStatus === "FAILED" || order.paymentStatus === "CANCELLED") && (
        <div className={`${styles.status} ${styles.statusWarn}`} role="status">
          <strong>{order.paymentStatus === "CANCELLED" ? "Ödeme iptal edildi." : "Ödeme tamamlanamadı."}</strong>
          <span>Sepetiniz ve rezervasyonunuz süre dolana kadar korunur; tekrar deneyebilirsiniz.</span>
          <Button disabled={busy} onClick={() => void retry()}>{busy ? "Yönlendiriliyor…" : "Ödemeyi tekrar dene"}</Button>
        </div>
      )}

      {order?.status === "AWAITING_PAYMENT" && !settled && (
        <div className={styles.status} role="status">
          <strong>{polls >= POLL_LIMIT ? "Ödeme onayı henüz gelmedi." : "Ödemeniz doğrulanıyor…"}</strong>
          <span>Siparişiniz ödeme sağlayıcısının onayı gelene kadar ödendi sayılmaz.</span>
          {polls >= POLL_LIMIT && (
            <Button variant="secondary" onClick={() => setPolls(0)}>Durumu tekrar kontrol et</Button>
          )}
        </div>
      )}

      {(order?.status === "EXPIRED" || order?.status === "CANCELLED") && (
        <div className={`${styles.status} ${styles.statusWarn}`} role="status">
          <strong>Siparişin ödeme süresi doldu.</strong>
          <span>Ürünler sepetinde duruyorsa tekrar ödeme adımına geçebilirsin.</span>
        </div>
      )}

      <div className={styles.links}>
        <a href="/hesabim">Siparişlerim</a>
        <a href="/">Alışverişe devam et</a>
      </div>
    </section>
  );
}
