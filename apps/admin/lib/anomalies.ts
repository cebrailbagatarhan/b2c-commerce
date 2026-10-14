export type AnomalyType =
  | "STOCK_DROP" | "STOCK_JUMP" | "NEGATIVE_STOCK" | "PRICE_INCREASE" | "PRICE_DROP" | "PRICE_ZERO"
  | "SKU_DEACTIVATED_WITH_OPEN_ORDERS";
export type AnomalySeverity = "WARNING" | "CRITICAL";

export type Anomaly = {
  id: number; type: AnomalyType; severity: AnomalySeverity; source: "ERP_SYNC" | "ERP_RECONCILE" | "ADMIN_EDIT";
  skuId: number | null; productId: number | null; skuCode: string; productName: string | null;
  oldValue: number | null; newValue: number | null; changePercent: number | null; detail: Record<string, unknown>;
  createdAt: string; reviewedAt: string | null; reviewedBy: number | null; reviewedByName: string | null; reviewNote: string | null;
};
export type AnomalyPage = { items: Anomaly[]; total: number; page: number; size: number };
export type AnomalySummary = { unreviewedCritical: number; unreviewedWarning: number; unreviewedTotal: number; oldestUnreviewedCritical: string | null };

export const anomalyTypeLabels: Record<AnomalyType, string> = {
  STOCK_DROP: "Stok düşüşü", STOCK_JUMP: "Stok sıçraması", NEGATIVE_STOCK: "Negatif stok (ERP)",
  PRICE_INCREASE: "Fiyat artışı", PRICE_DROP: "Fiyat düşüşü", PRICE_ZERO: "Fiyat sıfır / kaldırıldı",
  SKU_DEACTIVATED_WITH_OPEN_ORDERS: "Açık siparişli SKU pasife alındı",
};
export const anomalySourceLabels: Record<Anomaly["source"], string> = {
  ERP_SYNC: "ERP senkronizasyonu", ERP_RECONCILE: "ERP mutabakatı", ADMIN_EDIT: "Panel düzenlemesi",
};
export const severityLabels: Record<AnomalySeverity, string> = { WARNING: "Uyarı", CRITICAL: "Kritik" };

export function isStockType(type: AnomalyType): boolean {
  return type === "STOCK_DROP" || type === "STOCK_JUMP" || type === "NEGATIVE_STOCK";
}
