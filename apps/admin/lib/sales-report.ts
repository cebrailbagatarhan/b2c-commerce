import type { CsvRow } from "./admin-csv";

export type ReportGroup = "day" | "week" | "month";
export type ReportMeta = { from: string; to: string; group: string; timeZone: string; top: number };
export type ReportTotals = {
  orders: number; merchandise: number; discount: number; shipping: number; net: number; tax: number; gross: number;
  averageOrderValue: number; averageNetOrderValue: number;
  /** Part of `discount` given by automatic promotions; the rest is coupon discount. */
  promotionDiscount?: number;
};
export type ReportPeriod = {
  periodStart: string; orders: number; merchandise: number; discount: number; shipping: number; net: number; tax: number;
  gross: number; averageOrderValue: number; newCustomers: number; returningCustomers: number;
};
export type ReportOverview = {
  meta: ReportMeta; totals: ReportTotals; series: ReportPeriod[];
  customers: { newCustomers: number; returningCustomers: number; total: number };
  excludedOrders: Record<string, number>;
};
export type DimensionRow = {
  id: number | null; code: string | null; label: string; other: boolean; quantity: number; orders: number | null;
  merchandise: number; discount: number; net: number; tax: number; gross: number; sharePercent: number;
};
export type ReportDimension = { meta: ReportMeta; dimension: string; gross: number; groupCount: number; rows: DimensionRow[] };
export type CouponRow = {
  code: string; discountType: string | null; discountValue: number | null; orders: number; discount: number;
  merchandise: number; net: number; gross: number; averageDiscount: number;
};
export type ReportCoupons = {
  meta: ReportMeta; paidOrders: number; couponOrders: number; couponOrderSharePercent: number; totalDiscount: number; rows: CouponRow[];
};
export type PromotionReportRow = {
  promotionId: number; name: string; type: string; orders: number; discount: number; averageDiscount: number;
};
export type ReportPromotions = {
  meta: ReportMeta; paidOrders: number; promotionOrders: number; promotionOrderSharePercent: number; totalDiscount: number;
  rows: PromotionReportRow[];
};
export type ReturnRow = { id: number | null; code: string | null; label: string; soldQuantity: number; returnedQuantity: number; returnRatePercent: number };
export type ReportReturns = {
  meta: ReportMeta; dimension: string; soldQuantity: number; returnedQuantity: number; returnRatePercent: number; rows: ReturnRow[];
};

export const excludedLabels: Record<string, string> = {
  AWAITING_PAYMENT: "Ödeme bekleyen", PAYMENT_REVIEW: "Ödeme incelemesinde", CANCELLED: "İptal edilen", EXPIRED: "Süresi dolan",
};

export function reportQuery(from: string, to: string, extra: Record<string, string> = {}): string {
  return new URLSearchParams({ from, to, ...extra }).toString();
}

export function isoDay(date: Date): string {
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Europe/Istanbul" }).format(date);
}

export function periodLabel(start: string, group: string): string {
  const [y, m, d] = start.split("-").map(Number);
  const date = new Date(Date.UTC(y, m - 1, d));
  const options: Intl.DateTimeFormatOptions = group === "month"
    ? { month: "long", year: "numeric", timeZone: "UTC" }
    : { day: "2-digit", month: "short", timeZone: "UTC" };
  const text = new Intl.DateTimeFormat("tr-TR", options).format(date);
  return group === "week" ? `${text} haftası` : text;
}

export function salesReportRows(
  overview: ReportOverview, categories: ReportDimension, brands: ReportDimension, products: ReportDimension,
  coupons: ReportCoupons, returns: ReportReturns, promotions?: ReportPromotions,
): CsvRow[] {
  const dim = (title: string, d: ReportDimension): CsvRow[] => [
    [title], ["Ad", "Kod", "Adet", "Sipariş", "Ürün tutarı (TRY)", "İndirim (TRY)", "Net (TRY)", "KDV (TRY)", "Brüt (TRY)", "Pay (%)"],
    ...d.rows.map((r) => [r.label, r.code, r.quantity, r.orders, r.merchandise, r.discount, r.net, r.tax, r.gross, r.sharePercent]),
    [],
  ];
  const t = overview.totals;
  return [
    ["Satış raporu", `${overview.meta.from} – ${overview.meta.to}`, `Gruplama: ${overview.meta.group}`, overview.meta.timeZone],
    ["Yalnız ödenmiş (PAID) siparişler; iptal, süresi dolan, ödeme bekleyen ve ödeme incelemesindeki siparişler dahil değildir."],
    [],
    ["Toplam"],
    ["Sipariş", "Ürün tutarı (TRY)", "İndirim (TRY)", "Kargo (TRY)", "Net (TRY)", "KDV (TRY)", "Brüt (TRY)", "Ort. sepet brüt (TRY)", "Ort. sepet net (TRY)", "Yeni müşteri", "Mevcut müşteri"],
    [t.orders, t.merchandise, t.discount, t.shipping, t.net, t.tax, t.gross, t.averageOrderValue, t.averageNetOrderValue, overview.customers.newCustomers, overview.customers.returningCustomers],
    [],
    ["Dönem kırılımı"],
    ["Dönem başı", "Sipariş", "Ürün tutarı (TRY)", "İndirim (TRY)", "Kargo (TRY)", "Net (TRY)", "KDV (TRY)", "Brüt (TRY)", "Ort. sepet (TRY)", "Yeni müşteri", "Mevcut müşteri"],
    ...overview.series.map((p) => [p.periodStart, p.orders, p.merchandise, p.discount, p.shipping, p.net, p.tax, p.gross, p.averageOrderValue, p.newCustomers, p.returningCustomers]),
    [],
    ...dim("Kategori", categories), ...dim("Marka", brands), ...dim("Ürün / SKU", products),
    ["Kupon"], ["Kupon", "Sipariş", "İndirim (TRY)", "Ürün tutarı (TRY)", "Net (TRY)", "Brüt (TRY)", "Ort. indirim (TRY)"],
    ...coupons.rows.map((c) => [c.code, c.orders, c.discount, c.merchandise, c.net, c.gross, c.averageDiscount]),
    [],
    ...(promotions ? [
      ["Otomatik kampanyalar"], ["Kampanya", "Tip", "Sipariş", "İndirim (TRY)", "Ort. indirim (TRY)"],
      ...promotions.rows.map((p) => [p.name, p.type, p.orders, p.discount, p.averageDiscount]),
      ["Toplam kampanya indirimi", "", promotions.promotionOrders, promotions.totalDiscount],
      [],
    ] : []),
    [`İade oranı (${returns.dimension === "category" ? "kategori" : "ürün"})`, "Satılan adet", "İade talebi adedi", "Oran (%)"],
    ["Toplam", returns.soldQuantity, returns.returnedQuantity, returns.returnRatePercent],
    ...returns.rows.map((r) => [r.label, r.soldQuantity, r.returnedQuantity, r.returnRatePercent]),
  ];
}
