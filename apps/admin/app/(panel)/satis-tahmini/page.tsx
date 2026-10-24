import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SalesScreen } from "../../_components/sales-screen";

export const metadata: Metadata = { title: `Satış tahmini | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="sales"><SalesScreen /></AdminAccess>;
}
