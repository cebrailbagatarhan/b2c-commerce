import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { RecommendationsScreen } from "../../_components/recommendations-screen";

export const metadata: Metadata = { title: `Birlikte alınanlar | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="recommendations"><RecommendationsScreen /></AdminAccess>;
}
