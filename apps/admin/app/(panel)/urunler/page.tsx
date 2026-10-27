import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ProductsScreen } from "../../_components/products-screen";

export const metadata: Metadata = { title: `Ürünler | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="products"><ProductsScreen /></AdminAccess>;
}
