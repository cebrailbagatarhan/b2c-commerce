import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { DevMailboxScreen } from "../../_components/dev-mailbox-screen";

export const metadata: Metadata = { title: `Geliştirme posta kutusu | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="devMailbox"><DevMailboxScreen /></AdminAccess>;
}
