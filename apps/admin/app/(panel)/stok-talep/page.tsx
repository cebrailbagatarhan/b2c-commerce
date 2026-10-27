import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { DemandScreen } from "../../_components/demand-screen";

export const metadata: Metadata = { title: `Stok / talep | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="demand"><DemandScreen /></AdminAccess>;
}
