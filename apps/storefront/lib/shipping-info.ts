/** Shipping rule as exposed by GET /api/v1/pricing/shipping-info. Anything null/absent is not shown. */
export type ShippingInfo = {
  currency: "TRY";
  shippingGross: number;
  freeShippingThreshold: number;
  dispatchMinBusinessDays: number | null;
  dispatchMaxBusinessDays: number | null;
};

const formatter = new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" });

export function dispatchText(min: number | null | undefined, max: number | null | undefined): string | null {
  if (min == null || max == null || !Number.isInteger(min) || !Number.isInteger(max) || min < 0 || max < min) return null;
  if (max === 0) return "Siparişler aynı iş günü kargoya hazırlanır.";
  return min === max
    ? `Siparişler tahmini ${max} iş günü içinde kargoya verilir.`
    : `Siparişler tahmini ${min}–${max} iş günü içinde kargoya verilir.`;
}

export function shippingText(info: Pick<ShippingInfo, "shippingGross" | "freeShippingThreshold">): string | null {
  const fee = Number(info.shippingGross);
  const threshold = Number(info.freeShippingThreshold);
  if (!Number.isFinite(fee) || fee < 0) return null;
  if (fee === 0) return "Kargo ücretsizdir.";
  if (Number.isFinite(threshold) && threshold > 0) {
    return `Kargo ücreti ${formatter.format(fee)}; ${formatter.format(threshold)} ve üzeri siparişlerde ücretsiz.`;
  }
  return `Kargo ücreti ${formatter.format(fee)}.`;
}

/**
 * Cart guidance based on the backend's configured shipping threshold and the
 * merchandise total AFTER promotions/coupons. Never infer a shipping promise
 * when the rule or the amount is missing/invalid.
 */
export function freeShippingProgressText(
  info: Pick<ShippingInfo, "shippingGross" | "freeShippingThreshold">,
  merchandiseAfterDiscount: number,
): string | null {
  const fee = Number(info.shippingGross);
  const threshold = Number(info.freeShippingThreshold);
  if (!Number.isFinite(fee) || fee <= 0 || !Number.isFinite(threshold) || threshold <= 0
    || !Number.isFinite(merchandiseAfterDiscount) || merchandiseAfterDiscount < 0) return null;
  const remainingCents = Math.max(0, Math.round((threshold - merchandiseAfterDiscount) * 100));
  if (remainingCents === 0) return "Sepetin ücretsiz kargo sınırına ulaştı.";
  return `Ücretsiz kargo için ${formatter.format(remainingCents / 100)} daha ürün ekleyebilirsin.`;
}
