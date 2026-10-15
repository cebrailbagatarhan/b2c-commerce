import type { CartQuote } from "@/lib/cart-client";
import styles from "./discount-rows.module.css";

function money(value: number) {
  return new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(value);
}

/**
 * Discount lines of the cart and checkout summary. Every amount comes from the server quote:
 * each applied promotion by its customer-facing name, then the coupon share. Quotes without
 * promotions keep the single "İndirim" line.
 */
export function DiscountRows({ quote }: { quote: CartQuote }) {
  const promotions = quote.promotions ?? [];
  if (promotions.length === 0) {
    if (quote.discount <= 0) return null;
    return <div className={styles.row}><small>İndirim</small><strong>−{money(quote.discount)}</strong></div>;
  }
  const promotionTotal = quote.promotionDiscount ?? promotions.reduce((sum, promotion) => sum + promotion.discount, 0);
  const couponDiscount = quote.couponDiscount ?? Math.max(0, Math.round((quote.discount - promotionTotal) * 100) / 100);
  return (
    <>
      {promotions.map((promotion) => (
        <div className={styles.row} key={promotion.id} data-promotion-id={promotion.id}>
          <small>{promotion.name}</small>
          <strong>−{money(promotion.discount)}</strong>
        </div>
      ))}
      {couponDiscount > 0 && (
        <div className={styles.row}>
          <small>{quote.couponCode ? `Kupon (${quote.couponCode})` : "Kupon indirimi"}</small>
          <strong>−{money(couponDiscount)}</strong>
        </div>
      )}
    </>
  );
}
