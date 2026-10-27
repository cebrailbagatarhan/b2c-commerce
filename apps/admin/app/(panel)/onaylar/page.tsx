import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { ApprovalsScreen } from "../../_components/approvals-screen";

export const metadata: Metadata = { title: `Onay bekleyenler | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="approvals"><ApprovalsScreen /></AdminAccess>;
}
