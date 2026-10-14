"use client";

import { Button } from "@29harf/ui";
import { StoreHeader } from "@/app/components/store-header";
import styles from "./route-state.module.css";

const skeleton = "skeleton";

export function RouteError({ title, text, reset }: { title: string; text?: string; reset: () => void }) {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className={styles.error}>
        <span>Bir şey ters gitti</span>
        <h1>{title}</h1>
        <p role="alert">{text ?? "Sayfa şu anda yüklenemedi. Bağlantını kontrol edip tekrar deneyebilirsin."}</p>
        <div className={styles.actions}>
          <Button onClick={reset}>Tekrar dene</Button>
          <a href="/">Ana sayfaya dön</a>
        </div>
      </main>
    </>
  );
}

type Variant = "product" | "list" | "cart" | "account" | "order" | "lookup";

/** Keeps the real header (no shift) and reserves roughly the final content height. */
export function RouteSkeleton({ variant, label }: { variant: Variant; label: string }) {
  return (
    <>
      <StoreHeader />
      <main id="main-content" className={styles.page} aria-busy="true" aria-label={label}>
        <div className={`${skeleton} ${styles.bar}`} />
        {variant === "product" && (
          <div className={styles.split}>
            <div className={`${skeleton} ${styles.media}`} />
            <div className={styles.stack}>
              <div className={`${skeleton} ${styles.bar}`} />
              <div className={`${skeleton} ${styles.title}`} />
              <div className={`${skeleton} ${styles.block}`} />
              <div className={`${skeleton} ${styles.blockTall}`} />
              <div className={`${skeleton} ${styles.block}`} />
            </div>
          </div>
        )}
        {variant === "list" && (
          <>
            <div className={`${skeleton} ${styles.title}`} />
            <div className={styles.grid}>{Array.from({ length: 8 }).map((_, index) => <div className={`${skeleton} ${styles.card}`} key={index} />)}</div>
          </>
        )}
        {variant === "cart" && (
          <>
            <div className={`${skeleton} ${styles.title}`} />
            <div className={styles.split}>
              <div className={styles.row}>{Array.from({ length: 3 }).map((_, index) => <div className={`${skeleton} ${styles.line}`} key={index} />)}</div>
              <div className={`${skeleton} ${styles.blockTall}`} />
            </div>
          </>
        )}
        {(variant === "account" || variant === "order" || variant === "lookup") && (
          <>
            <div className={`${skeleton} ${styles.title}`} />
            <div className={styles.row}>
              <div className={`${skeleton} ${styles.blockTall}`} />
              <div className={`${skeleton} ${styles.line}`} />
              {variant === "order" && <div className={`${skeleton} ${styles.line}`} />}
            </div>
          </>
        )}
      </main>
    </>
  );
}
