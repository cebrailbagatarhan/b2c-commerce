import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { OrdersScreen } from "../../_components/orders-screen";

export const metadata: Metadata = { title: `Siparişler | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="orders"><OrdersScreen /></AdminAccess>;
}
