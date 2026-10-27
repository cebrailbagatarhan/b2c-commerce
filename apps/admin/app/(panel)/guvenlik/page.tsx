import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SecurityScreen } from "../../_components/staff-two-factor";

export const metadata: Metadata = { title: `Hesap güvenliği | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="security"><SecurityScreen /></AdminAccess>;
}
