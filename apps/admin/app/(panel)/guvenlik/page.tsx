import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SecurityScreen } from "../../_components/staff-two-factor";

export const metadata: Metadata = { title: "Hesap güvenliği | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="security"><SecurityScreen /></AdminAccess>;
}
