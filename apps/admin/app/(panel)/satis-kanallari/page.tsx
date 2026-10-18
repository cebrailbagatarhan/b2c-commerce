import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SalesFeedsScreen } from "../../_components/sales-feeds-screen";

export const metadata: Metadata = { title: "Satış kanalları | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="salesFeeds"><SalesFeedsScreen /></AdminAccess>;
}
