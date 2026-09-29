// Editorial category illustrations generated for 29 Harf; never use as a SKU photo.
const categories = new Set(["kirtasiye", "elektronik", "ev-yasam", "kisisel-bakim", "anne-cocuk", "spor-outdoor", "bilgisayar-aksesuar", "telefon-aksesuar", "mutfak", "ofis", "canta-seyahat", "hobi-oyun", "kitap", "pet-shop"]);
export function categoryPhoto(slug: string): string | undefined {
  return categories.has(slug) ? `/images/categories/${slug}.webp` : undefined;
}
