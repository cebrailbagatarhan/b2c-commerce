import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SystemHealthScreen } from "../../_components/system-health-screen";

export const metadata: Metadata = { title: "Sistem durumu | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="systemHealth"><SystemHealthScreen /></AdminAccess>;
}
