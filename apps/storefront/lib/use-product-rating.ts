"use client";

import { useEffect, useState } from "react";
import type { ProductRating } from "@/lib/product-review-data";

const TTL_MS = 60_000;
const cache = new Map<string, { at: number; value: ProductRating | null }>();
let queue = new Set<string>();
let waiters: Array<() => void> = [];
let scheduled = false;

function flush() {
  scheduled = false;
  const slugs = [...queue];
  const done = waiters;
  queue = new Set();
  waiters = [];
  if (slugs.length === 0) return;
  const chunks: string[][] = [];
  for (let index = 0; index < slugs.length; index += 48) chunks.push(slugs.slice(index, index + 48));
  void Promise.all(chunks.map(async (chunk) => {
    try {
      const response = await fetch(`/api/v1/catalog/ratings?slugs=${chunk.map(encodeURIComponent).join(",")}`, {
        headers: { Accept: "application/json" },
      });
      if (!response.ok) throw new Error(String(response.status));
      const body = await response.json() as { items?: ProductRating[] };
      const found = new Map((body.items ?? []).map((item) => [item.slug, item]));
      const at = Date.now();
      for (const slug of chunk) cache.set(slug, { at, value: found.get(slug) ?? null });
    } catch {
      // Ratings are optional decoration: a failure just means no rating on the card.
      const at = Date.now();
      for (const slug of chunk) cache.set(slug, { at: at - TTL_MS + 5_000, value: null });
    }
  })).then(() => done.forEach((resolve) => resolve()));
}

function request(slug: string): Promise<void> {
  return new Promise((resolve) => {
    queue.add(slug);
    waiters.push(resolve);
    if (!scheduled) {
      scheduled = true;
      setTimeout(flush, 30);
    }
  });
}

/**
 * Real rating for a product card. List pages pass the rating they already loaded on the server
 * (`initial`); only where that is unavailable the client falls back to one batched request per page.
 * Returns null until loaded and whenever the product has no counted review, so cards never show
 * placeholder stars.
 */
export function useProductRating(slug: string, enabled: boolean, initial?: ProductRating | null): ProductRating | null {
  const [rating, setRating] = useState<ProductRating | null>(() => {
    const hit = cache.get(slug);
    return hit && Date.now() - hit.at < TTL_MS ? hit.value : null;
  });
  // `initial` comes from the server render: undefined = unknown (fetch here), null = known to have none.
  const known = initial !== undefined;
  useEffect(() => {
    if (!enabled || known) return;
    let active = true;
    const hit = cache.get(slug);
    if (hit && Date.now() - hit.at < TTL_MS) {
      setRating(hit.value);
      return;
    }
    void request(slug).then(() => {
      if (active) setRating(cache.get(slug)?.value ?? null);
    });
    return () => { active = false; };
  }, [slug, enabled, known]);
  return known ? initial : rating;
}
