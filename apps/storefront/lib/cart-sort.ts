/** Client-side display order only. Cart pricing and checkout keep the server's order and totals. */
export type CartSortMode = "original" | "name-asc" | "name-desc";

const turkishNames = new Intl.Collator("tr-TR", { sensitivity: "base", numeric: true });

export function sortCartLines<T extends { productName: string }>(
  lines: readonly T[],
  mode: CartSortMode,
): T[] {
  const ordered = [...lines];
  if (mode === "original") return ordered;
  if (mode !== "name-asc" && mode !== "name-desc") return ordered;
  const direction = mode === "name-asc" ? 1 : -1;
  return ordered.sort((a, b) => direction * turkishNames.compare(a.productName, b.productName));
}
