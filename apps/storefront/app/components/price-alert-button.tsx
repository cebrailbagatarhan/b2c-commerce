"use client";

import { useEffect, useState, type FormEvent } from "react";
import { accountGet, accountMutation } from "@/lib/account-client";
import { formatDemoPrice } from "@/lib/demo-catalog";
import { parseTargetPrice, priceAlertSummary, sanitizePriceAlerts, type PriceAlertItem } from "@/lib/price-alert";
import { safeNext } from "@/lib/safe-next";
import styles from "./price-alert-button.module.css";

const formatTl = (value: number) => formatDemoPrice(Math.round(value * 100));

/**
 * "Fiyatı düşünce haber ver" for one SKU, shown whether or not it is in stock. The optional target
 * price is only validated here for convenience; the server re-checks it against the live price.
 * Remount with key={skuCode} when the SKU changes.
 */
export function PriceAlertButton({ slug, skuCode, currentPriceMinor }: { slug: string; skuCode: string; currentPriceMinor: number }) {
  const [alert, setAlert] = useState<PriceAlertItem | null>(null);
  const [signedIn, setSignedIn] = useState<boolean | null>(null);
  const [open, setOpen] = useState(false);
  const [target, setTarget] = useState("");
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState("");
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    accountGet<unknown>("price-alerts")
      .then((raw) => {
        if (!active) return;
        setSignedIn(true);
        setAlert(sanitizePriceAlerts(raw).find((item) => item.skuCode === skuCode) ?? null);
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
        <a className={styles.button} href={loginHref}>Fiyatı düşünce haber ver</a>
        <p className={styles.hint}>Fiyat alarmı için giriş yapman gerekir.</p>
      </div>
    );
  }

  function fail(requestError: unknown) {
    const status = (requestError as Error & { status?: number }).status;
    if (status === 401) {
      window.location.href = loginHref;
      return;
    }
    setError(status === 429
      ? "Çok fazla istek gönderdin. Lütfen biraz sonra tekrar dene."
      : status === 409
        ? "Fiyat alarmı sınırına ulaştın. Hesabından birini iptal edebilirsin."
        : status === 422
          ? "Hedef fiyat güncel fiyattan düşük olmalı."
          : "Fiyat alarmı güncellenemedi. Lütfen tekrar dene.");
  }

  async function subscribe(event: FormEvent) {
    event.preventDefault();
    setError("");
    setMessage("");
    const parsed = parseTargetPrice(target, currentPriceMinor);
    if (!parsed.ok) {
      setError(parsed.error);
      return;
    }
    setBusy(true);
    try {
      const saved = await accountMutation<unknown>(
        `price-alerts/${encodeURIComponent(skuCode)}`,
        "PUT",
        parsed.targetPrice === null ? undefined : { targetPrice: parsed.targetPrice },
      );
      setAlert(sanitizePriceAlerts([saved])[0] ?? null);
      setSignedIn(true);
      setOpen(false);
      setMessage("Fiyat düştüğünde e-posta ile haber vereceğiz.");
    } catch (requestError) {
      fail(requestError);
    } finally {
      setBusy(false);
    }
  }

  async function cancel() {
    setError("");
    setMessage("");
    setBusy(true);
    try {
      await accountMutation(`price-alerts/${encodeURIComponent(skuCode)}`, "DELETE");
      setAlert(null);
      setMessage("Fiyat alarmı iptal edildi.");
    } catch (requestError) {
      fail(requestError);
    } finally {
      setBusy(false);
    }
  }

  if (alert) {
    return (
      <div className={styles.root}>
        <button className={styles.button} type="button" onClick={() => void cancel()} disabled={busy}>Fiyat alarmını iptal et</button>
        <p className={styles.hint}>{priceAlertSummary(alert, formatTl)}</p>
        <p className={styles.hint} role="status" aria-live="polite">{message}</p>
        {error && <p className={`${styles.hint} ${styles.error}`} role="alert">{error}</p>}
      </div>
    );
  }

  return (
    <div className={styles.root}>
      <button
        className={styles.button}
        type="button"
        aria-expanded={open}
        aria-controls={`price-alert-form-${skuCode}`}
        onClick={() => setOpen((value) => !value)}
      >Fiyatı düşünce haber ver</button>
      {open && (
        <form id={`price-alert-form-${skuCode}`} className={styles.form} onSubmit={(event) => void subscribe(event)} noValidate>
          <label className={styles.field}>
            <span>Hedef fiyat (TL, isteğe bağlı)</span>
            <input
              inputMode="decimal"
              autoComplete="off"
              placeholder={`Örn. ${formatTl(Math.max(currentPriceMinor - 1, 1) / 100)}`}
              value={target}
              onChange={(event) => setTarget(event.target.value)}
            />
          </label>
          <small>Boş bırakırsan fiyatı şu anki {formatDemoPrice(currentPriceMinor)} tutarının altına düştüğünde haber veririz.</small>
          <button className={styles.button} type="submit" disabled={busy}>{busy ? "Kaydediliyor…" : "Alarmı kur"}</button>
        </form>
      )}
      <p className={styles.hint} role="status" aria-live="polite">{message}</p>
      {error && <p className={`${styles.hint} ${styles.error}`} role="alert">{error}</p>}
    </div>
  );
}
