export type SaleUnit = "ADET" | "KUTU" | "PAKET" | "KOLI" | "GRAM" | "KG" | "LITRE" | "METRE";
export type Variant = {
  id: number; version: number; sourceKind: "ADMIN" | "ERP"; variantKey: string; options: string;
  skuCode: string; barcode: string | null; unit: string; publicPrice: number | null;
  stockQuantity: number; vatRate: number; active: boolean;
  saleUnit?: SaleUnit; packageQuantity?: number;
};
export type VariantPage = {
  product: { id: number; name: string; sourceKind: "ADMIN" | "ERP" };
  items: Variant[]; total: number; page: number; size: number;
};

/** Closed unit list; must match the backend SaleUnit enum and the V38 check constraint. */
export const saleUnits: { value: SaleUnit; label: string; packaged: boolean }[] = [
  { value: "ADET", label: "Adet", packaged: false },
  { value: "KUTU", label: "Kutu", packaged: true },
  { value: "PAKET", label: "Paket", packaged: true },
  { value: "KOLI", label: "Koli", packaged: true },
  { value: "GRAM", label: "Gram", packaged: false },
  { value: "KG", label: "Kilogram", packaged: false },
  { value: "LITRE", label: "Litre", packaged: false },
  { value: "METRE", label: "Metre", packaged: false },
];
export const isPackagedUnit = (unit: string | undefined) => saleUnits.some(item => item.value === unit && item.packaged);

// Turkish vowel harmony for "-li/-lı/-lu/-lü" after a number, from the last pronounced word.
const unitsSuffix = ["lı", "li", "li", "lü", "lü", "li", "lı", "li", "li", "lu"]; // sıfır..dokuz (0 handled below)
const tensSuffix: Record<number, string> = { 1: "lu", 2: "li", 3: "lu", 4: "lı", 5: "li", 6: "lı", 7: "li", 8: "li", 9: "lı" };
function numberSuffix(n: number): string | null {
  if (!Number.isInteger(n) || n < 1 || n >= 1000) return null;
  if (n % 10 !== 0) return unitsSuffix[n % 10];
  if (n % 100 !== 0) return tensSuffix[(n / 10) % 10];
  return "lü"; // yüz, ... (100, 200 ...)
}

/** Readable unit text: "12'li kutu" for packages, plain unit name otherwise. */
export function unitLabel(unit: string | undefined, quantity: number | undefined): string {
  const info = saleUnits.find(item => item.value === unit) ?? saleUnits[0];
  if (!info.packaged) return info.label;
  const word = info.label.toLocaleLowerCase("tr-TR");
  if (quantity === undefined || quantity === 1) return info.label;
  const suffix = numberSuffix(quantity);
  return suffix ? `${quantity}'${suffix} ${word}` : `${quantity.toLocaleString("tr-TR")} adetlik ${word}`;
}
