import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { AnomalyScreen } from "../../_components/anomaly-screen";

export const metadata: Metadata = { title: "Veri uyarıları | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="anomalies"><AnomalyScreen /></AdminAccess>;
}
