import type { CsvRow } from "./admin-csv";

export type ReportName = "ozet" | "satis-tahmini" | "stok-talep" | "katalog" | "satis-raporu";
export type AnalyticsReport = {
  name: ReportName;
  title: string;
  scope: string;
  rows: readonly CsvRow[];
  generatedAt: Date;
};

export function analyticsReport(name: ReportName, rows: readonly CsvRow[]): AnalyticsReport {
  const details = {
    katalog: { title: "Ürün kontrol listesi", scope: `Uygulanan filtrelerde ${Math.max(0, rows.length - 1)} ürün (sınır 5000). Ürün başına ilk SKU; tüm varyantların dökümü değildir. İndirme anındaki veriler. Kodların sıfırlarını korumak için XLSX kullanın; CSV sütunlarını metin olarak içe aktarın.` },
    ozet: { title: "Üye ve satış özeti", scope: "Görüntülenen 7/30 günlük göstergeler. Tutarlar TRY cinsinden ödenmiş sipariş toplamlarıdır; net kâr değildir." },
    "satis-tahmini": { title: "Satış tahmini", scope: "Görüntülenen örnek ve tahmin verileri. Tutarlar TRY cinsindedir. Hesaplanamayan tahminler boş bırakılır." },
    "satis-raporu": { title: "Satış raporu", scope: "Seçilen tarih aralığı ve gruplama. Yalnız ödenmiş (PAID) siparişler; iptal, süresi dolan, ödeme bekleyen ve ödeme incelemesindeki siparişler dahil değildir. Tutarlar TRY; müşteri sayıları yalnız adettir." },
    "stok-talep": { title: "Stok ve talep raporu", scope: `Görüntülenen ${Math.max(0, rows.length - 1)} SKU kaydı (en fazla 200). Yalnız PAID siparişler. Hesaplanamayan tahminler boş bırakılır.` },
  };
  return { name, ...details[name], rows, generatedAt: new Date() };
}

export function reportTimestamp(date: Date): string {
  return new Intl.DateTimeFormat("tr-TR", { dateStyle: "medium", timeStyle: "medium", timeZone: "Europe/Istanbul" }).format(date) + " (Europe/Istanbul)";
}
