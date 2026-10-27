/**
 * "Fiyatı düşünce haber ver": pure helpers. The server is the authority on prices; these only
 * validate what a customer types before it is sent, and never compute money for display.
 */

export type TargetPriceResult =
  | { ok: true; targetPrice: number | null }
  | { ok: false; error: string };

/**
 * Parses an optional target price typed in Turkish or plain notation ("80", "80,5", "80.50").
 * Empty input means "any drop". The target must be positive, have at most two decimals and be
 * strictly below the current price. Math is done in whole kuruş to avoid float drift.
 */
export function parseTargetPrice(raw: string, currentPriceMinor: number): TargetPriceResult {
  const text = raw.trim();
  if (text === "") return { ok: true, targetPrice: null };
  const match = /^(\d{1,9})(?:[.,](\d{1,2}))?$/.exec(text);
  if (!match) return { ok: false, error: "Hedef fiyatı örneğin 249,90 biçiminde yaz." };
  const minor = Number(match[1]) * 100 + Number((match[2] ?? "").padEnd(2, "0") || "0");
  if (minor <= 0) return { ok: false, error: "Hedef fiyat sıfırdan büyük olmalı." };
  if (!Number.isFinite(currentPriceMinor) || currentPriceMinor <= 0) {
    return { ok: false, error: "Güncel fiyat bilinmiyor; daha sonra tekrar dene." };
  }
  if (minor >= currentPriceMinor) return { ok: false, error: "Hedef fiyat güncel fiyattan düşük olmalı." };
  return { ok: true, targetPrice: minor / 100 };
}

export type PriceAlertItem = {
  skuCode: string;
  variantKey: string;
  productName: string;
  productSlug: string;
  currentPrice: number | null;
  priceAtSubscription: number;
  targetPrice: number | null;
  createdAt: string;
};

export function priceAlertSummary(item: Pick<PriceAlertItem, "targetPrice" | "priceAtSubscription">, format: (value: number) => string): string {
  return item.targetPrice === null
    ? `${format(item.priceAtSubscription)} altına düşünce e-posta gönderilecek`
    : `${format(item.targetPrice)} veya altına düşünce e-posta gönderilecek`;
}

/** Keeps only well-formed rows from the API so a bad payload never breaks the account page. */
export function sanitizePriceAlerts(raw: unknown): PriceAlertItem[] {
  if (!Array.isArray(raw)) return [];
  const out: PriceAlertItem[] = [];
  for (const entry of raw) {
    if (!entry || typeof entry !== "object") continue;
    const item = entry as Record<string, unknown>;
    if (typeof item.skuCode !== "string" || typeof item.productSlug !== "string" || typeof item.productName !== "string") continue;
    const baseline = Number(item.priceAtSubscription);
    if (!Number.isFinite(baseline)) continue;
    const target = item.targetPrice === null || item.targetPrice === undefined ? null : Number(item.targetPrice);
    if (target !== null && !Number.isFinite(target)) continue;
    const current = item.currentPrice === null || item.currentPrice === undefined ? null : Number(item.currentPrice);
    out.push({
      skuCode: item.skuCode,
      variantKey: typeof item.variantKey === "string" ? item.variantKey : "",
      productName: item.productName,
      productSlug: item.productSlug,
      currentPrice: current !== null && Number.isFinite(current) ? current : null,
      priceAtSubscription: baseline,
      targetPrice: target,
      createdAt: typeof item.createdAt === "string" ? item.createdAt : "",
    });
  }
  return out;
}
