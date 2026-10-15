import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { RecommendationsScreen } from "../../_components/recommendations-screen";

export const metadata: Metadata = { title: "Birlikte alınanlar | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="recommendations"><RecommendationsScreen /></AdminAccess>;
}
