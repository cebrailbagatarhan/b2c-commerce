import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { CatalogHealthScreen } from "../../_components/catalog-health-screen";
import { RequiredAttributesEditor } from "../../_components/required-attributes-editor";

export const metadata: Metadata = { title: `Katalog sağlığı | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="catalogHealth"><CatalogHealthScreen /><RequiredAttributesEditor /></AdminAccess>;
}
