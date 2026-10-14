import type { AdminProduct } from "./admin-client";
import type { CsvRow } from "./admin-csv";

export const catalogQuality: Record<string, string> = {
  MISSING_BARCODE: "Barkod eksik", DUPLICATE_BARCODE: "Tekrarlanan barkod",
  MISSING_IMAGE: "Görsel eksik", MISSING_DESCRIPTION: "Açıklama eksik", NO_STOCK: "Stok yok",
  MISSING_CATEGORY: "Kategori eksik", MISSING_PRICE: "Fiyat eksik veya 0", LONG_NAME: "Çok uzun ad", NO_STOCK_ACTIVE: "Aktif ürün, stok yok",
  MISSING_REQUIRED_ATTRIBUTE: "Zorunlu özellik eksik",
};

export function catalogRows(products: AdminProduct[]): readonly CsvRow[] {
  return [["Ürün ID", "Ürün adı", "Kaynak", "Kategori", "SKU (ilk)", "Barkod (ilk)", "SKU sayısı", "Fiyat (TRY)", "Stok (ilk SKU)", "Yayın", "Aktif", "Kontroller"],
    ...products.map(p => [String(p.id), p.name, p.sourceKind, p.categoryName, p.skuCode, p.barcode, p.skuCount, p.publicPrice, p.stockQuantity, p.publicationStatus, p.active ? "Evet" : "Hayır", p.qualityIssues.map(issue => catalogQuality[issue] ?? issue).join("; ")])];
}
