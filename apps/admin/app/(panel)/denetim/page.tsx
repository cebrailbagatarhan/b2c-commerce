import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { AuditScreen } from "../../_components/audit-screen";

export const metadata: Metadata = { title: "Denetim kaydı | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="audit"><AuditScreen /></AdminAccess>;
}
