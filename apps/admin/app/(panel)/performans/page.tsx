import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { WebVitalsScreen } from "../../_components/web-vitals-screen";

export const metadata: Metadata = { title: "Performans | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="webVitals"><WebVitalsScreen /></AdminAccess>;
}
