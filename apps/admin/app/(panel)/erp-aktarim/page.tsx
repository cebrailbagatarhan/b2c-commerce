import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { OrderExportScreen } from "../../_components/order-export-screen";

export const metadata: Metadata = { title: `ERP aktarımı | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="orderExports"><OrderExportScreen /></AdminAccess>;
}
