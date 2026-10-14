import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { LabelsScreen } from "../../_components/labels-screen";

export const metadata: Metadata = { title: "Barkod etiketleri | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="labels"><LabelsScreen /></AdminAccess>;
}
