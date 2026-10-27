import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { WebVitalsScreen } from "../../_components/web-vitals-screen";

export const metadata: Metadata = { title: `Performans | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="webVitals"><WebVitalsScreen /></AdminAccess>;
}
