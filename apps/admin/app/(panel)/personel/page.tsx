import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { StaffScreen } from "../../_components/staff-screen";

export const metadata: Metadata = { title: `Personel | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="staff"><StaffScreen /></AdminAccess>;
}
