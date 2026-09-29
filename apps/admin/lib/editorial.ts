export type EditorialImage = { assetId: number | null; alt: string; x: number; y: number };
export type EditorialDocument = {
  hero: { title: string; text: string; label: string; href: string; image: EditorialImage };
  categories: { slug: string; image: EditorialImage }[];
  sections: string[];
  stories: { title: string; text: string; href: string; image: EditorialImage }[];
};
export type EditorialState = { version: number; draft: EditorialDocument; published: EditorialDocument | null; publishedAt: string | null };
export const blankImage = (): EditorialImage => ({ assetId: null, alt: "", x: 50, y: 50 });
export const sectionLabels: Record<string,string> = { hero: "Karşılama", categories: "Kategoriler", featured: "Öne çıkanlar", stories: "Tanıtım kartları", daily: "Günlük seçimler" };
