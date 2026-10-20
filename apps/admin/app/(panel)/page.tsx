import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../_components/admin-shell";
import { OverviewScreen } from "../_components/overview-screen";

export const metadata: Metadata = { title: `Özet | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="overview"><OverviewScreen /></AdminAccess>;
}
