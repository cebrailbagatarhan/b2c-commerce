import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { SalesFeedsScreen } from "../../_components/sales-feeds-screen";

export const metadata: Metadata = { title: `Satış kanalları | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="salesFeeds"><SalesFeedsScreen /></AdminAccess>;
}
