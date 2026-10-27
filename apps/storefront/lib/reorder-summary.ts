/** Pure copy helpers for the reorder result (no imports so node --test can load it). */
type Reason = "UNAVAILABLE" | "OUT_OF_STOCK" | "STOCK_LIMITED" | "LINE_LIMIT" | "CART_FULL" | null;

const reasonText: Record<NonNullable<Reason>, string> = {
  UNAVAILABLE: "artık satışta değil",
  OUT_OF_STOCK: "stokta yok",
  STOCK_LIMITED: "stok yetersiz olduğu için adet azaltıldı",
  LINE_LIMIT: "ürün başına adet sınırı nedeniyle azaltıldı",
  CART_FULL: "sepette yeterli yer yok",
};

export function reasonLabel(reason: Reason): string {
  return reason ? reasonText[reason] : "";
}

/** One-line headline; per-line details are rendered separately. */
export function reorderHeadline(result: { added: unknown[]; reduced: unknown[]; skipped: unknown[] }): string {
  const inCart = result.added.length + result.reduced.length;
  if (inCart === 0) return "Bu siparişteki ürünlerin hiçbiri şu an sepete eklenemedi.";
  return `${inCart} ürün güncel fiyat ve stokla sepetine eklendi.`;
}
