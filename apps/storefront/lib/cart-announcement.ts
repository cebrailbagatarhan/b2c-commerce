/** Screen-reader summary of the cart after an update: item count, grand total and applied promotions. */
export type AnnouncementQuote = {
  grandTotal: number;
  couponCode?: string | null;
  promotions?: { name: string; discount: number }[] | null;
} | null;

function money(value: number): string {
  return new Intl.NumberFormat("tr-TR", { style: "currency", currency: "TRY" }).format(value);
}

export function cartAnnouncement(itemCount: number, quote: AnnouncementQuote): string {
  if (itemCount <= 0) return "Sepetin boş.";
  const parts = [`Sepet güncellendi: ${itemCount} ürün`];
  if (quote) {
    parts.push(`genel toplam ${money(quote.grandTotal)}`);
    const promotions = (quote.promotions ?? []).filter((promotion) => promotion.discount > 0);
    if (promotions.length > 0) {
      parts.push(`uygulanan kampanyalar: ${promotions.map((p) => `${p.name} (${money(p.discount)} indirim)`).join(", ")}`);
    }
    if (quote.couponCode) parts.push(`kupon ${quote.couponCode} uygulandı`);
  }
  return parts.join(", ") + ".";
}
