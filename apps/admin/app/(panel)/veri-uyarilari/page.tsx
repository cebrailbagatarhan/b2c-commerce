import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { AnomalyScreen } from "../../_components/anomaly-screen";

export const metadata: Metadata = { title: `Veri uyarıları | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="anomalies"><AnomalyScreen /></AdminAccess>;
}
