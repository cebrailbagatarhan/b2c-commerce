import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { LabelsScreen } from "../../_components/labels-screen";

export const metadata: Metadata = { title: `Barkod etiketleri | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="labels"><LabelsScreen /></AdminAccess>;
}
