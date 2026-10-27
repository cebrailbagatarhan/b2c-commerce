import type { DemandForecast, Overview, SalesForecast } from "./admin-client";
import type { CsvRow } from "./admin-csv";

// Export the already authorized API snapshot; do not recalculate business data.
export function overviewRows(data: Overview): CsvRow[] {
  return [
    ["Toplam üye", "Doğrulanmış üye", "Aktif üye (7 gün)", "Başarılı giriş (7 gün)", "Ödenmiş sipariş (7 gün)", "Ödenmiş sipariş tutarı (7 gün, TRY)", "Ödenmiş sipariş (30 gün)", "Ödenmiş sipariş tutarı (30 gün, TRY)"],
    [data.membersTotal, data.membersVerified, data.activeMembers7d, data.logins7d, data.paidOrders7d, data.revenue7d, data.paidOrders30d, data.revenue30d],
  ];
}

export function salesRows(data: SalesForecast): CsvRow[] {
  return [
    ["Veri kalitesi", "Yöntem", "Örnek gün sayısı", "Örnekteki ödenmiş sipariş", "Gerçek tutar (7 gün, TRY)", "Örnek dönem tutarı (TRY)", "Tahmini tutar (sonraki 7 gün, TRY)", "Tahmini tutar (sonraki 30 gün, TRY)", "Tahmini sipariş (sonraki 7 gün)", "Açıklama"],
    [data.dataQuality, data.method, data.sampleDays, data.paidOrdersInSample, data.actualRevenue7d, data.actualRevenueSample, data.forecastRevenue7d, data.forecastRevenue30d, data.forecastOrders7d, data.note],
  ];
}

export function demandRows(data: readonly DemandForecast[]): CsvRow[] {
  return [
    ["SKU", "Ürün adı", "Örnek gün sayısı", "Satılan adet (7 gün)", "Satılan adet (30 gün)", "Stok adedi", "Tahmini adet (sonraki 7 gün)", "Beklenen günlük adet", "Stok kapsama (gün)", "Stok riski", "Veri kalitesi"],
    ...data.map((row) => [row.skuCode, row.productName, row.sampleDays, row.units7d, row.units30d, row.stockQuantity, row.forecastUnits7d, row.expectedDailyUnits, row.stockCoverDays, row.stockRisk, row.dataQuality]),
  ];
}
