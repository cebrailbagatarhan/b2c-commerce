import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { OrderExportScreen } from "../../_components/order-export-screen";

export const metadata: Metadata = { title: "ERP aktarımı | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="orderExports"><OrderExportScreen /></AdminAccess>;
}
