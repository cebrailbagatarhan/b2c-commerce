/** Types and labels for the shopping-channel feed status page (/satis-kanallari). Read-only. */

export type GoogleMerchantFeedStatus = {
  enabled: boolean;
  baseUrlConfigured: boolean;
  active: boolean;
  tokenRequired: boolean;
  cacheSeconds: number;
  generatedAt: string | null;
  itemCount: number;
  excludedCount: number;
  totalCandidates: number;
  truncated: boolean;
  excluded: Record<string, number>;
  warnings: Record<string, number>;
  error: string | null;
};

/** Hard exclusions: the SKU is NOT in the feed. */
export const feedExclusionLabels: Record<string, string> = {
  MISSING_PRICE: "Fiyat yok veya sıfır",
  MISSING_IMAGE: "Geçerli görsel yok",
  MISSING_BRAND: "Marka yok",
  MISSING_DESCRIPTION: "Açıklama yok",
  MISSING_SKU: "SKU kodu yok",
  ID_TOO_LONG: "SKU kodu 50 karakterden uzun",
  UNSUPPORTED_SALE_UNIT: "Ağırlık/hacim/uzunluk birimiyle satılıyor (desteklenmiyor)",
  UNSUPPORTED_CURRENCY: "Para birimi TRY değil",
  MAX_ITEMS_EXCEEDED: "En çok ürün sınırı aşıldı (FEED_MAX_ITEMS)",
};

/** Warnings: the SKU IS in the feed, with identifier_exists=no. */
export const feedWarningLabels: Record<string, string> = {
  MISSING_GTIN: "Barkod yok (identifier_exists=no ile yayınlanır)",
  INVALID_GTIN: "Barkod geçerli bir GTIN/EAN/UPC değil (identifier_exists=no ile yayınlanır)",
};

export function feedReasonLabel(labels: Record<string, string>, code: string) {
  return labels[code] ?? code;
}

export function feedStateText(status: GoogleMerchantFeedStatus): string {
  if (!status.enabled) return "Kapalı (FEED_GOOGLE_MERCHANT_ENABLED açık değil)";
  if (!status.baseUrlConfigured) return "Kapalı (FEED_PUBLIC_BASE_URL tanımlı/geçerli değil)";
  if (status.error) return "Açık ama oluşturulamadı";
  return "Açık";
}
