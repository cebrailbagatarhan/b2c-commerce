import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { StaffScreen } from "../../_components/staff-screen";

export const metadata: Metadata = { title: "Personel | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="staff"><StaffScreen /></AdminAccess>;
}
