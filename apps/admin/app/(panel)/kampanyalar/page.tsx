import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { CampaignsScreen } from "../../_components/campaigns-screen";

export const metadata: Metadata = { title: "Kampanyalar | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="campaigns"><CampaignsScreen /></AdminAccess>;
}
