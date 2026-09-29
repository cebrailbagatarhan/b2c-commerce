import { apiGet } from "./catalog-data";
export type EditorialImage = { assetId: number | null; alt: string; x: number; y: number };
export type EditorialDocument = {
  hero: { title: string; text: string; label: string; href: string; image: EditorialImage };
  categories: { slug: string; image: EditorialImage }[];
  sections: string[];
  stories: { title: string; text: string; href: string; image: EditorialImage }[];
};
export async function loadEditorial(): Promise<EditorialDocument|null> {
  if(process.env.STOREFRONT_CATALOG_SOURCE==="fixture")return null;
  try{return await apiGet<EditorialDocument>("/api/v1/catalog/editorial");}catch{return null;}
}
