import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { CatalogHealthScreen } from "../../_components/catalog-health-screen";

export const metadata: Metadata = { title: "Katalog sağlığı | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="catalogHealth"><CatalogHealthScreen /></AdminAccess>;
}
