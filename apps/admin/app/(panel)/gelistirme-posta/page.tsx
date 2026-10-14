import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { DevMailboxScreen } from "../../_components/dev-mailbox-screen";

export const metadata: Metadata = { title: "Geliştirme posta kutusu | 29 Harf AVM Yönetim" };
export default function Page() {
  return <AdminAccess section="devMailbox"><DevMailboxScreen /></AdminAccess>;
}
