export type Variant = {
  id: number; version: number; sourceKind: "ADMIN" | "ERP"; variantKey: string; options: string;
  skuCode: string; barcode: string | null; unit: string; publicPrice: number | null;
  stockQuantity: number; vatRate: number; active: boolean;
};
export type VariantPage = {
  product: { id: number; name: string; sourceKind: "ADMIN" | "ERP" };
  items: Variant[]; total: number; page: number; size: number;
};
