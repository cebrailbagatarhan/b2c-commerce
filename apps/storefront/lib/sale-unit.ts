/**
 * Sale unit text shared by product detail and cart. The unit is shown only where it changes
 * the meaning of "1 adet": package units ("12'li kutu") and measured units. Plain ADET stays silent.
 * Codes match the backend SaleUnit enum.
 */
export type SaleUnitCode = "ADET" | "KUTU" | "PAKET" | "KOLI" | "GRAM" | "KG" | "LITRE" | "METRE";

const names: Record<SaleUnitCode, string> = {
  ADET: "adet", KUTU: "kutu", PAKET: "paket", KOLI: "koli", GRAM: "gram", KG: "kilogram", LITRE: "litre", METRE: "metre",
};
const packaged = new Set<string>(["KUTU", "PAKET", "KOLI"]);

// Turkish vowel harmony for "-li/-lı/-lu/-lü" after a number, chosen by the last pronounced word.
const ones = ["lı", "li", "li", "lü", "lü", "li", "lı", "li", "li", "lu"];
const tens: Record<number, string> = { 1: "lu", 2: "li", 3: "lu", 4: "lı", 5: "li", 6: "lı", 7: "li", 8: "li", 9: "lı" };
function suffix(n: number): string | null {
  if (!Number.isInteger(n) || n < 1 || n >= 1000) return null;
  if (n % 10 !== 0) return ones[n % 10];
  if (n % 100 !== 0) return tens[(n / 10) % 10];
  return "lü";
}

const capitalise = (value: string) => value.charAt(0).toLocaleUpperCase("tr-TR") + value.slice(1);

/** Returns "12'li kutu", "Kilogram" ... or null when nothing needs saying (ADET or unknown). */
export function saleUnitLabel(unit: string | null | undefined, quantity: number | null | undefined): string | null {
  if (!unit || unit === "ADET" || !(unit in names)) return null;
  const word = names[unit as SaleUnitCode];
  if (!packaged.has(unit) || quantity === null || quantity === undefined || quantity === 1) return capitalise(word);
  const s = suffix(quantity);
  return s ? `${quantity}'${s} ${word}` : `${quantity.toLocaleString("tr-TR")} adetlik ${word}`;
}
