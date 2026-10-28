"use client";

import { useEffect, useState } from "react";
import { dispatchText, freeShippingProgressText, shippingText, type ShippingInfo } from "@/lib/shipping-info";
import styles from "./store-extras.module.css";

let cached: ShippingInfo | null = null;

/**
 * Delivery, returns and payment note. Shipping figures come from the backend pricing config;
 * the dispatch estimate appears only when it is configured, and no delivery date is ever promised.
 */
export function DeliveryInfo({ heading = "Teslimat ve iade", cartMerchandiseAfterDiscount }: { heading?: string; cartMerchandiseAfterDiscount?: number }) {
  const [info, setInfo] = useState<ShippingInfo | null>(cached);

  useEffect(() => {
    if (cached) return;
    const controller = new AbortController();
    fetch("/api/v1/pricing/shipping-info", { signal: controller.signal, cache: "no-store" })
      .then((response) => (response.ok ? (response.json() as Promise<ShippingInfo>) : null))
      .then((payload) => {
        if (!payload || controller.signal.aborted) return;
        cached = payload;
        setInfo(payload);
      })
      .catch(() => {});
    return () => controller.abort();
  }, []);

  const shipping = info ? shippingText(info) : null;
  const dispatch = info ? dispatchText(info.dispatchMinBusinessDays, info.dispatchMaxBusinessDays) : null;
  const progress = info && cartMerchandiseAfterDiscount !== undefined
    ? freeShippingProgressText(info, cartMerchandiseAfterDiscount)
    : null;

  return (
    <section className={styles.delivery} aria-label={heading}>
      <h2>{heading}</h2>
      <ul>
        {shipping && <li><strong>Kargo</strong><span>{shipping}</span></li>}
        {progress && <li><strong>Ücretsiz kargo hedefi</strong><span>{progress}</span></li>}
        {dispatch && <li><strong>Sevk</strong><span>{dispatch}</span></li>}
        <li>
          <strong>İade</strong>
          <span>Teslim aldığın siparişler için iade talebini Hesabım üzerinden oluşturabilirsin. <a href="/yardim">İade ve yardım bilgileri</a></span>
        </li>
        <li><strong>Ödeme</strong><span>Ödeme adımı şifreli bağlantı üzerinden yürütülür; kart bilgileri bu mağazada saklanmaz.</span></li>
      </ul>
    </section>
  );
}
