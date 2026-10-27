"use client";

import { useEffect, useState } from "react";
import { buildShareUrl, webSharePayload, whatsappShareHref } from "@/lib/share";
import styles from "./store-extras.module.css";

export function ShareButtons({ title, path, canonical }: { title: string; path: string; canonical?: string | null }) {
  const [url, setUrl] = useState(() => buildShareUrl({ canonical, path }));
  const [canNativeShare, setCanNativeShare] = useState(false);
  const [status, setStatus] = useState("");

  useEffect(() => {
    setUrl(buildShareUrl({ canonical, origin: window.location.origin, path }));
    setCanNativeShare(typeof navigator.share === "function");
  }, [canonical, path]);

  async function nativeShare() {
    try {
      await navigator.share(webSharePayload(title, url));
    } catch (error) {
      if ((error as Error).name !== "AbortError") setStatus("Paylaşım açılamadı. Bağlantıyı kopyalayabilirsin.");
    }
  }

  async function copy() {
    try {
      await navigator.clipboard.writeText(url);
      setStatus("Bağlantı kopyalandı.");
    } catch {
      setStatus("Kopyalanamadı. Adres çubuğundaki bağlantıyı kullanabilirsin.");
    }
    window.setTimeout(() => setStatus(""), 3000);
  }

  return (
    <div className={styles.share} role="group" aria-label="Ürünü paylaş">
      <span>Paylaş</span>
      {canNativeShare && <button type="button" className={styles.shareButton} onClick={() => void nativeShare()}>Paylaşım menüsü</button>}
      <button type="button" className={styles.shareButton} onClick={() => void copy()}>Bağlantıyı kopyala</button>
      <a className={styles.shareButton} href={whatsappShareHref(title, url)} target="_blank" rel="noopener noreferrer">WhatsApp ile gönder</a>
      <p className={styles.shareStatus} role="status" aria-live="polite">{status}</p>
    </div>
  );
}
