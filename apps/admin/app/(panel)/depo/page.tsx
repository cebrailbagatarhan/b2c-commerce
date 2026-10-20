import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { WarehouseScreen } from "../../_components/warehouse-screen";

export const metadata: Metadata = { title: `Depo | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="warehouse"><WarehouseScreen /></AdminAccess>;
}
