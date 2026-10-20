import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { AuditScreen } from "../../_components/audit-screen";

export const metadata: Metadata = { title: `Denetim kaydı | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="audit"><AuditScreen /></AdminAccess>;
}
