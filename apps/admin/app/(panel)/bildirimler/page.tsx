import { brand } from "@29harf/ui/brand";
import type { Metadata } from "next";
import { AdminAccess } from "../../_components/admin-shell";
import { NotificationsScreen } from "../../_components/notifications-screen";

export const metadata: Metadata = { title: `Bildirimler | ${brand.name} Yönetim` };
export default function Page() {
  return <AdminAccess section="notifications"><NotificationsScreen /></AdminAccess>;
}
