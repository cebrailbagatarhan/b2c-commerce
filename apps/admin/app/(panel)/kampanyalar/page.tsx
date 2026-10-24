import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { CampaignsScreen } from "../../_components/campaigns-screen";

export const metadata: Metadata = { title: `Kampanyalar | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="campaigns"><CampaignsScreen /></AdminAccess>;
}
