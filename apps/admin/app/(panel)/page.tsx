import type { Metadata } from "next";
import { AdminAccess } from "../_components/admin-shell";
import { OverviewScreen } from "../_components/overview-screen";

export const metadata: Metadata = { title: "Özet | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="overview"><OverviewScreen /></AdminAccess>;
}
