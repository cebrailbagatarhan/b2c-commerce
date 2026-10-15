import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { PromotionsScreen } from "../../_components/promotions-screen";

export const metadata: Metadata = { title: "Otomatik kampanyalar | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="promotions"><PromotionsScreen /></AdminAccess>;
}
