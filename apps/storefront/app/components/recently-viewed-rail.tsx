"use client";

import { brand } from "@29harf/ui/brand";
import { useEffect, useState } from "react";
import { ProductPhoto } from "@/app/components/product-photo";
import { formatDemoPrice } from "@/lib/demo-catalog";
import {
  browserStorage,
  clearRecentlyViewed,
  RECENTLY_VIEWED_KEY,
  RECENTLY_VIEWED_MAX,
  readRecentlyViewed,
  recordRecentlyViewed,
  railSlugs,
  batchLookupPath,
} from "@/lib/recently-viewed";
import styles from "./store-extras.module.css";

type Summary = {
  slug: string;
  brand: string | null;
  name: string;
  publicPrice: number;
  imageUrl: string | null;
  imageAlt: string | null;
};

/**
 * "Son baktıkların": slugs live only in this browser; name, price and publication state are always
 * fetched fresh from the API, so unpublished products silently drop out. Hidden when empty.
 */
export function RecentlyViewedRail({ recordSlug, excludeSlug }: { recordSlug?: string; excludeSlug?: string }) {
  const [items, setItems] = useState<Summary[]>([]);

  useEffect(() => {
    const storage = browserStorage();
    const stored = recordSlug ? recordRecentlyViewed(storage, recordSlug) : readRecentlyViewed(storage);
    const slugs = railSlugs(stored, excludeSlug ?? recordSlug);
    if (slugs.length === 0) return;

    const controller = new AbortController();
    fetch(batchLookupPath(slugs), {
      signal: controller.signal,
      cache: "no-store",
      headers: { Accept: "application/json" },
    })
      .then((response) => (response.ok ? (response.json() as Promise<{ items?: Summary[] }>) : null))
      .then((page) => {
        if (!page?.items || controller.signal.aborted) return;
        const live = page.items.slice(0, RECENTLY_VIEWED_MAX);
        setItems(live);
        // Forget products that are no longer published so the list does not grow stale.
        const liveSlugs = new Set(live.map((item) => item.slug));
        const keep = stored.filter((slug) => slug === (excludeSlug ?? recordSlug) || liveSlugs.has(slug));
        if (keep.length !== stored.length) {
          try {
            storage?.setItem(RECENTLY_VIEWED_KEY, JSON.stringify(keep));
          } catch {}
        }
      })
      .catch(() => {});
    return () => controller.abort();
  }, [recordSlug, excludeSlug]);

  if (items.length === 0) return null;

  return (
    <section className={styles.rail} aria-labelledby="recently-viewed-title">
      <div className={styles.railHead}>
        <h2 id="recently-viewed-title">Son baktıkların</h2>
        <button
          type="button"
          className={styles.clear}
          aria-label="Son baktıklarım listesini temizle"
          onClick={() => {
            clearRecentlyViewed(browserStorage());
            setItems([]);
          }}
        >Temizle</button>
      </div>
      <ul className={styles.railList}>
        {items.map((item) => (
          <li className={styles.railItem} key={item.slug}>
            <a className={styles.railCard} href={`/urun/${encodeURIComponent(item.slug)}`}>
              <span className={styles.railMedia}>
                <ProductPhoto src={item.imageUrl ?? undefined} alt="" />
              </span>
              <span className={styles.railBrand}>{item.brand ?? brand.name}</span>
              <span className={styles.railName}>{item.name}</span>
              <span className={styles.railPrice}>{formatDemoPrice(Math.round(Number(item.publicPrice) * 100))}</span>
            </a>
          </li>
        ))}
      </ul>
    </section>
  );
}
