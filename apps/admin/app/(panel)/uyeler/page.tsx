import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { MembersScreen } from "../../_components/members-screen";

export const metadata: Metadata = { title: `Üyeler | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="members"><MembersScreen /></AdminAccess>;
}
