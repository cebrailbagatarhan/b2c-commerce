import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { MembersScreen } from "../../_components/members-screen";

export const metadata: Metadata = { title: "Üyeler | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="members"><MembersScreen /></AdminAccess>;
}
