import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { WarehouseScreen } from "../../_components/warehouse-screen";

export const metadata: Metadata = { title: "Depo | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="warehouse"><WarehouseScreen /></AdminAccess>;
}
