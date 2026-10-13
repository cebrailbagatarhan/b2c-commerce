"use client";

import { useEffect, useState } from "react";
import { accountGet, accountMutation, type StockAlertItem } from "@/lib/account-client";
import { safeNext } from "@/lib/safe-next";
import styles from "./stock-alert-button.module.css";

/** "Gelince haber ver" for one out-of-stock SKU. Remount with key={skuCode} when the SKU changes. */
export function StockAlertButton({ slug, skuCode }: { slug: string; skuCode: string }) {
  const [subscribed, setSubscribed] = useState(false);
  const [signedIn, setSignedIn] = useState<boolean | null>(null);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    accountGet<StockAlertItem[]>("stock-alerts")
      .then((items) => {
        if (!active) return;
        setSignedIn(true);
        setSubscribed(items.some((item) => item.skuCode === skuCode));
      })
      .catch((requestError: Error & { status?: number }) => {
        if (active) setSignedIn(requestError.status === 401 ? false : null);
      });
    return () => { active = false; };
  }, [skuCode]);

  const loginHref = `/hesap/giris?next=${encodeURIComponent(safeNext(`/urun/${slug}`) ?? "/")}`;

  if (signedIn === false) {
    return (
      <div className={styles.root}>
        <a className={styles.button} href={loginHref}>Gelince haber ver</a>
        <p className={styles.hint}>Stok haberi için giriş yapman gerekir.</p>
      </div>
    );
  }

  async function toggle() {
    setError("");
    setMessage("");
    setBusy(true);
    try {
      if (subscribed) {
        await accountMutation(`stock-alerts/${encodeURIComponent(skuCode)}`, "DELETE");
        setSubscribed(false);
        setMessage("Stok haberi iptal edildi.");
      } else {
        await accountMutation(`stock-alerts/${encodeURIComponent(skuCode)}`, "PUT");
        setSubscribed(true);
        setSignedIn(true);
        setMessage("Ürün tekrar stoğa girdiğinde e-posta ile haber vereceğiz.");
      }
    } catch (requestError) {
      const status = (requestError as Error & { status?: number }).status;
      if (status === 401) {
        window.location.href = loginHref;
        return;
      }
      setError(status === 429
        ? "Çok fazla istek gönderdin. Lütfen biraz sonra tekrar dene."
        : (requestError as Error).message || "Stok haberi güncellenemedi. Lütfen tekrar dene.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className={styles.root}>
      <button className={styles.button} type="button" onClick={() => void toggle()} disabled={busy} aria-pressed={subscribed}>
        {subscribed ? "Stok haberini iptal et" : "Gelince haber ver"}
      </button>
      <p className={styles.hint} role="status" aria-live="polite">{message}</p>
      {error && <p className={`${styles.hint} ${styles.error}`} role="alert">{error}</p>}
    </div>
  );
}
