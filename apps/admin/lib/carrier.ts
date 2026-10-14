export const carrierStatus: Record<string, string> = {
  PENDING: "Kargo kaydı sırada",
  IN_PROGRESS: "Kargo firmasına gönderiliyor",
  CREATED: "Kargo kaydı oluşturuldu",
  FAILED: "Geçici hata; otomatik yeniden denenecek",
  DEAD: "Kargo kaydı oluşturulamadı",
  CANCEL_REQUESTED: "İptal ediliyor",
  CANCELLED: "Kargo kaydı iptal edildi",
};

export const trackingStatus: Record<string, string> = {
  CREATED: "Kargo kaydı oluşturuldu",
  PICKED_UP: "Kargo firması teslim aldı",
  IN_TRANSIT: "Yolda",
  OUT_FOR_DELIVERY: "Dağıtımda",
  DELIVERED: "Teslim edildi",
  DELIVERY_FAILED: "Teslimat denemesi başarısız",
  RETURNED_TO_SENDER: "Göndericiye iade",
};

export type CarrierEvent = { status: string; label: string; occurredAt: string; location: string | null; source: string };

export type CarrierItem = {
  packageKey: string;
  status: string;
  trackingStatus: string | null;
  trackingStatusAt: string | null;
  parcelCount: number;
  desi: number | null;
  weightKg: number | null;
  trackingNumber: string | null;
  publicTrackingUrl: string | null;
  labelAvailable: boolean;
  labelFormat: "PDF" | "ZPL" | null;
  attempts: number;
  outcomeUnknown: boolean;
  lastError: string | null;
  canCancel: boolean;
  canRetry: boolean;
  createdAt: string;
  updatedAt: string;
  events: CarrierEvent[];
};

export type CarrierOrderView = {
  orderKey: string;
  gateway: { enabled: boolean; provider: string; displayName: string };
  packed: boolean;
  canRequest: boolean;
  items: CarrierItem[];
};

/** Only a URL the carrier itself returned (https) is ever linked; nothing is built from a tracking number. */
export function safePublicUrl(url: string | null): string | null {
  if (!url) return null;
  try {
    return new URL(url).protocol === "https:" ? url : null;
  } catch {
    return null;
  }
}

export function isPending(item: Pick<CarrierItem, "status">): boolean {
  return item.status === "PENDING" || item.status === "IN_PROGRESS" || item.status === "CANCEL_REQUESTED";
}

export function labelHref(orderKey: string, packageKey: string): string {
  return `/api/admin/carrier-shipments/orders/${encodeURIComponent(orderKey)}/packages/${encodeURIComponent(packageKey)}/label`;
}
