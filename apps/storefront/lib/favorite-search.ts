/** Local-only, accent-insensitive search for a customer's loaded favorites. */
function normalize(value: string): string {
  return value.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLocaleLowerCase("tr-TR").replace(/ı/g, "i");
}

export function filterFavorites<T extends { name: string; brand?: string | null }>(favorites: readonly T[], query: string): T[] {
  const term = normalize(query.trim());
  if (!term) return [...favorites];
  return favorites.filter((favorite) => normalize(`${favorite.name} ${favorite.brand ?? ""}`).includes(term));
}
