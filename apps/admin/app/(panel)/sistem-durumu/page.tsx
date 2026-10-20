import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SystemHealthScreen } from "../../_components/system-health-screen";

export const metadata: Metadata = { title: `Sistem durumu | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="systemHealth"><SystemHealthScreen /></AdminAccess>;
}
