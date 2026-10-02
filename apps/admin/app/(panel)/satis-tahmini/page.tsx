import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SalesScreen } from "../../_components/sales-screen";

export const metadata: Metadata = { title: "Satış tahmini | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="sales"><SalesScreen /></AdminAccess>;
}
