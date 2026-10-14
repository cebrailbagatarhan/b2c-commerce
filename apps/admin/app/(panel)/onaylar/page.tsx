import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ApprovalsScreen } from "../../_components/approvals-screen";

export const metadata: Metadata = { title: "Onay bekleyenler | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="approvals"><ApprovalsScreen /></AdminAccess>;
}
